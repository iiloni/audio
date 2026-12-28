#!/usr/bin/env bash
# Builds, checks and installs Audio from this checkout. See WORKTREES.md.
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"

# From the checkout, whatever directory this was called from: Gradle's daemon notes that one as whose
# build it is, which build-memory.py goes by.
gradle() {
    (cd "$repo_root" && exec ./gradlew "$@")
}

require_toolchain() {
    if [[ ! -d $ANDROID_HOME ]]; then
        echo "Android SDK not found at $ANDROID_HOME. Install it or set ANDROID_HOME." >&2
        exit 1
    fi
    local java=java version
    [[ -z ${JAVA_HOME:-} ]] || java="$JAVA_HOME/bin/java"
    if ! version=$("$java" -XshowSettings:properties -version 2>&1 | awk -F' = ' '/java.specification.version/ {print $2}') ||
        [[ -z $version ]]; then
        echo "No Java found. Install JDK 21 and put it on PATH or set JAVA_HOME." >&2
        exit 1
    fi
    if ((${version%%.*} < 21)); then
        echo "Audio builds with JDK 21 or newer; found Java $version. Set JAVA_HOME to a JDK 21." >&2
        exit 1
    fi
}

# --- Taking turns --------------------------------------------------------------------------
# Tests and builds from several checkouts at once exhaust the machine, so every repo's runs on a host
# take turns in one pool. The files, their order and what may wait where are a contract between those
# repos (docs/turn-queue.md in iiloni/foundation): change nothing of it here alone. Audio takes the
# checkout's own lock (descriptor 8), the gate (7), a slot (9) and the checkout's build lock (4), in that order.
# The descriptors stay open, in Gradle's client too, until the command ends. Never unlink a lock file: a
# waiter could still be locking the original inode.

# `light` for a run that needs less memory than the others (scripts/build-memory.py).
run_size=heavy

git_dir() {
    git -C "$repo_root" rev-parse --absolute-git-dir
}

# How many slots the pool has: the same rule in every repo.
count_slots() {
    local setting="The detected slot count" cpus mem_kb
    if [[ -n ${AUDIO_TEST_SLOTS+x} ]]; then
        slots=$AUDIO_TEST_SLOTS setting=AUDIO_TEST_SLOTS
    elif [[ -n ${DEV_TEST_SLOTS+x} ]]; then
        slots=$DEV_TEST_SLOTS setting=DEV_TEST_SLOTS
    else
        slots=1
        cpus=$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 1)
        mem_kb=$(awk '/^MemTotal:/ {print $2}' /proc/meminfo 2>/dev/null || echo 0)
        if [[ $cpus =~ ^[0-9]+$ && $mem_kb =~ ^[0-9]+$ ]] && ((cpus >= 12 && mem_kb >= 24 * 1024 * 1024)); then
            slots=$((cpus / 4 < 4 ? cpus / 4 : 4))
        fi
    fi
    if [[ ! $slots =~ ^[1-9][0-9]*$ ]]; then
        echo "$setting must be a positive integer (AUDIO_TEST_SLOTS takes precedence over DEV_TEST_SLOTS)." >&2
        return 2
    fi
}

# Takes the gate and then a free slot for the run $1, and returns holding both. Sets slot_lock.
claim_slot() {
    local run=$1 slot lock status announced=false holders=()
    exec 7>>"$turn_dir/queue.lock"
    if ! flock -n 7; then
        echo "Queued behind earlier runs for a dev test slot."
        # Should this run be killed here, flock outlives it until its turn comes; do not let it keep
        # the checkout's lock.
        flock 7 8>&-
    fi
    while :; do
        for ((slot = 1; slot <= slots; slot++)); do
            lock="$turn_dir/slot-$slot.lock"
            exec 9>>"$lock"
            if flock -n 9; then
                # Others read what runs, where and since when from this line, so it is written in this form,
                # and at once: until then a held slot has the line of an earlier run. One that is given
                # back keeps its line, as nobody reads that of a free slot.
                echo "$run in $repo_root since $(date +%H:%M)" >"$lock" || return
                slot_lock=$lock
                return 0
            else
                status=$?
                [[ $status == 1 ]] || return "$status"
            fi
            exec 9>&-
            $announced || holders+=("  Slot $slot: $(<"$lock")")
        done
        if ! $announced; then
            echo "Waiting for a free dev test slot. Active runs:"
            printf '%s\n' "${holders[@]}"
            announced=true
        fi
        # Should this run be killed here, neither may sleep keep the locks.
        sleep 1 7>&- 8>&-
    done
}

build_memory() {
    # Nobody else is on GitHub's runners.
    [[ -z ${GITHUB_ACTIONS:-} ]] && command -v python3 >/dev/null || return 0
    AUDIO_TURN_DIR=$turn_dir AUDIO_SLOT_LOCK=${slot_lock:-} AUDIO_RUN_SIZE=$run_size \
        python3 -I "$repo_root/scripts/build-memory.py" "$@" 7>&- 8>&- 9>&-
}

# Waits for a turn to run "$@", a command with Gradle's arguments.
wait_for_turn() {
    if ! command -v flock >/dev/null; then
        echo "flock not found; running $1 without waiting for other worktrees." >&2
        return
    fi
    local slots turn_dir slot_lock='' waited=0 begun status note=$1
    count_slots || return
    turn_dir=${DEV_TURN_DIR:-${XDG_RUNTIME_DIR:-${TMPDIR:-/tmp}}/dev-turn-slots-$(id -u)}
    # Only the slot directory itself needs to be private.
    # shellcheck disable=SC2174
    mkdir -p -m 700 "$turn_dir"
    if [[ ! -O $turn_dir ]]; then
        echo "$turn_dir belongs to another user; set DEV_TURN_DIR to a directory of your own." >&2
        return 2
    fi

    exec 8>>"$(git_dir)/audio-turn.lock"
    if ! flock -n 8; then
        echo "Waiting for another run in $repo_root."
        flock 8
    fi
    [[ $run_size != light ]] || note+=" (light)"
    while :; do
        # Before it joins the queue, where nothing may wait for anything but a slot. That can take long,
        # so it looks again once it has one, and then gives both back rather than wait there.
        begun=$SECONDS
        build_memory wait "$waited" "$@" || return
        # Time in the queue does not count, but each time around does, or it could go on forever.
        waited=$((waited + SECONDS - begun + 10))
        claim_slot "$note" || return
        status=0
        build_memory check "$@" || status=$?
        ((status != 0)) || break
        exec 9>&- 7>&-
        slot_lock=''
        ((status == 75)) || return "$status"
    done
    # Let the next run in line take the head of the queue.
    exec 7>&-
    lock_build
}

# Waits on descriptor 4 for a build in progress in this checkout: two would write the same outputs.
# Always the last lock taken, so a run that is still queued for a slot does not hold up `android`.
lock_build() {
    command -v flock >/dev/null || return 0
    exec 4>>"$(git_dir)/audio-build.lock"
    if ! flock -n 4; then
        echo "Waiting for the build in progress in $repo_root."
        flock 4 8>&- 9>&-
    fi
}

# --- check ---------------------------------------------------------------------------------
static_checks() {
    python3 -I -B -m unittest discover --start-directory "$repo_root/scripts/tests"
    if command -v shellcheck >/dev/null; then
        shellcheck "$repo_root"/scripts/*.sh
    else
        echo "shellcheck not found; skipping shell script lint." >&2
    fi
}

# --- android -------------------------------------------------------------------------------
# Always the separate Audio Dev app: a debug-signed build under the released id would make the
# installer remove that app and its data. And always through adb with the device's serial, in -s or
# ANDROID_SERIAL: Gradle's install and connected tasks act on every attached device, and uninstall the
# app after.

# Prints the serial of the device to use: the one named, or the only one if a person is asking. The
# phone that is connected is usually the owner's, so an agent has to name its device.
select_device() {
    local wanted=$1 devices
    command -v adb >/dev/null || {
        echo "adb not found; install Android platform-tools." >&2
        return 1
    }
    mapfile -t devices < <(adb devices | awk 'NR > 1 && $2 == "device" {print $1}')
    if ((${#devices[@]} == 0)); then
        echo "No Android device connected. Plug one in over USB or run 'adb connect <ip>:<port>'." >&2
        return 1
    fi
    if [[ -z $wanted ]]; then
        if ((${#devices[@]} > 1)) || [[ ! -t 0 ]]; then
            echo "Name the device with --target <serial> or ANDROID_SERIAL; connected: ${devices[*]}." >&2
            return 1
        fi
        wanted=${devices[0]}
    elif ! printf '%s\n' "${devices[@]}" | grep -qxF -- "$wanted"; then
        echo "Device $wanted is not connected; connected: ${devices[*]}." >&2
        return 1
    fi
    echo "$wanted"
}

# Runs `adb install … <apk>` on the device ANDROID_SERIAL names, and says on descriptor 3 how much of the
# app has reached it, which adb itself does not. That takes ss, which is on Linux, and a device on the
# network. Otherwise, or if anything about the progress fails, this just installs.
adb_install() {
    local apk=${!#}
    # Without a name, adb would install on whichever device is connected.
    : "${ANDROID_SERIAL:?names the device to install on}"
    (
        pid=$BASHPID
        show_sent "$pid" "$(stat -Lc %s "$apk")" >&3 2>/dev/null &
        # In this shell's place, so that the reader can follow it and sees when it is gone.
        exec adb install "$@" 3>&-
    )
}

# What the device has confirmed on its connections with adb's server so far, in bytes. Other use of
# them during the install counts too, so the progress is an estimate.
arrived() { ss -tniH dst "$ANDROID_SERIAL" | grep -o 'bytes_acked:[0-9]*' | awk -F: '{ sum += $2 } END { print sum + 0 }'; }

# show_sent <process to follow> <size of the app in bytes>
# adb takes in several MB, or most of the app, before they leave, so how far it is in the file says little.
show_sent() {
    local pid=$1 size=$2 begun percent shown=0 step=${INSTALL_STEP:-5} format='%s\n'
    [[ $ANDROID_SERIAL == *:* ]] || return 0
    begun=$(arrived)
    ((begun > 0)) || return 0
    # A log gets a line for every 5%, or every INSTALL_STEP. A terminal shows one line that changes, and
    # what adb says next follows on it.
    [[ ! -t 1 ]] || step=1 format='\r\e[K%s. '
    while ((shown < 100)) && sleep 0.5; do
        percent=$((($(arrived) - begun) * 100 / size))
        ((percent <= 100)) || percent=100
        # Last, so that nothing appears after adb's result.
        [[ -d /proc/$pid/fd ]] || return 0
        ((percent >= shown + step)) || continue
        shown=$((percent - percent % step))
        # In one write, as adb writes to the same place.
        # shellcheck disable=SC2059
        printf "$format" "Sending the app: $shown% of $(((size + 500000) / 1000000)) MB"
    done
}

android() {
    local target=${ANDROID_SERIAL:-} type=debug serial apk output gradle_args=()
    while (($#)); do
        case $1 in
            --static) type=release ;;
            --target | --target=*)
                if [[ $1 == --target ]]; then
                    shift
                    target=${1:-}
                else
                    target=${1#--target=}
                fi
                if [[ -z $target ]]; then
                    echo "--target needs a device serial; see adb devices." >&2
                    return 2
                fi
                ;;
            *) gradle_args+=("$1") ;;
        esac
        (($# == 0)) || shift
    done
    require_toolchain
    serial=$(select_device "$target")

    # Takes no slot and waits for no memory: whoever runs this is waiting to try the app. The subshell
    # gives the build lock back before the install.
    (
        lock_build
        gradle ":app:assembleDev${type^}" "${gradle_args[@]}"
    )
    apk="$repo_root/app/build/outputs/apk/dev/$type/app-dev-$type.apk"
    echo "Installing Audio Dev ($type) on $serial."
    ANDROID_SERIAL=$serial adb_install -r "$apk" 3>&1
    # am can also report a failure only in what it prints.
    if ! output=$(adb -s "$serial" shell am start -n org.iloni.audio.dev/org.iloni.audio.MainActivity 2>&1) ||
        [[ $output == *Error* ]]; then
        printf '%s\n' "$output" >&2
        return 1
    fi
}

# -------------------------------------------------------------------------------------------
command=${1:-help}
[[ $# -eq 0 ]] || shift

case "$command" in
    check)
        require_toolchain
        static_checks
        wait_for_turn check "$@"
        gradle spotlessCheck :app:lintDevDebug :app:testDevDebugUnitTest :app:assembleDevDebug "$@"
        ;;
    test)
        filters=()
        while (($#)) && [[ $1 != -* ]]; do
            filters+=(--tests "*$1*")
            shift
        done
        ((${#filters[@]} == 0 || $# > 0)) || run_size=light
        require_toolchain
        wait_for_turn test "$@"
        gradle :app:testDevDebugUnitTest "${filters[@]}" "$@"
        ;;
    lint)
        require_toolchain
        wait_for_turn lint "$@"
        gradle spotlessCheck :app:lintDevDebug "$@"
        ;;
    format)
        require_toolchain
        gradle spotlessApply "$@"
        ;;
    build)
        channel=dev build_type=debug
        if (($#)) && [[ $1 != -* ]]; then
            channel=$1
            shift
            if (($#)) && [[ $1 != -* ]]; then
                build_type=$1
                shift
            fi
        fi
        case "$channel" in dev | stable) ;; *)
            echo "Unknown channel '$channel'; use dev or stable." >&2
            exit 2
            ;;
        esac
        case "$build_type" in debug | release) ;; *)
            echo "Unknown build type '$build_type'; use debug or release." >&2
            exit 2
            ;;
        esac
        [[ $build_type != debug || $# -gt 0 ]] || run_size=light
        require_toolchain
        wait_for_turn build "$@"
        gradle ":app:assemble${channel^}${build_type^}" "$@"
        echo "APK: $repo_root/app/build/outputs/apk/$channel/$build_type/"
        ;;
    android)
        android "$@"
        ;;
    help | -h | --help)
        cat <<'USAGE'
Usage: ./scripts/dev.sh <command>

  check [gradle args]  Everything CI checks: the scripts' tests (with the size of AGENTS.md),
                       shellcheck, ktlint (Spotless), Android lint, unit tests and the devDebug APK
  test [class]... [gradle args]
                       Unit tests: all, or only those of the classes named by any part of their
                       name, with .method for one test (test AppMetadata PlaceholderScreenTest)
  lint [gradle args]   ktlint (Spotless) and Android lint
  format [gradle args] Apply ktlint formatting (Spotless)
  build [dev|stable] [debug|release] [gradle args]
                       Assemble an APK, devDebug by default. devRelease is signed with the debug
                       key. stableRelease is unsigned unless ANDROID_KEYSTORE_PATH,
                       ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, ANDROID_KEY_PASSWORD,
                       AUDIO_VERSION_CODE and AUDIO_VERSION_NAME are set
  android [--target <serial>] [--static] [gradle args]
                       Build Audio Dev, install it on the device named by --target or
                       ANDROID_SERIAL, and open it. --static builds the optimized devRelease,
                       which replaces devDebug and keeps its data. Without a name, it takes the
                       only device connected, and only when run from a terminal. Over the
                       network it shows how much of the app has arrived, in steps of 5% or
                       INSTALL_STEP outside a terminal

ANDROID_HOME defaults to ~/Android/Sdk. JDK 21 or newer is required.

check, test, lint and build queue for a host-wide pool of dev test slots shared with the owner's
other repos ($DEV_TURN_DIR, default $XDG_RUNTIME_DIR/dev-turn-slots-<uid>), after waiting for up to
an hour until there is memory for a build: 9 GB for a debug APK or named tests, 10 GB for anything
else, or half of a smaller machine's. android never waits for either, only for a build in progress in
this checkout. DEV_TEST_SLOTS (or AUDIO_TEST_SLOTS, which wins) sets the number of slots, and
AUDIO_BUILD_MEMORY_MB the memory to wait for, where 0 turns that off. WORKTREES.md has the details.
USAGE
        ;;
    *)
        echo "Unknown command: $command" >&2
        echo "Run ./scripts/dev.sh help for available commands." >&2
        exit 2
        ;;
esac
