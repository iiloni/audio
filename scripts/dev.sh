#!/usr/bin/env bash
# Builds, checks and installs Swell from this checkout. See WORKTREES.md.
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"

# Foundation's, for `android` (docs/rules/ci-releases.md).
# shellcheck source=scripts/android-device.sh
source "$repo_root/scripts/android-device.sh"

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
        echo "Swell builds with JDK 21 or newer; found Java $version. Set JAVA_HOME to a JDK 21." >&2
        exit 1
    fi
}

# --- Taking turns --------------------------------------------------------------------------
# Tests and builds from several checkouts at once exhaust the machine, so every repo's runs on a host
# take turns in one pool. The files, their order and what may wait where are a contract between those
# repos (docs/turn-queue.md in iiloni/foundation): change nothing of it here alone. Swell takes the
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
    if [[ -n ${SWELL_TEST_SLOTS+x} ]]; then
        slots=$SWELL_TEST_SLOTS setting=SWELL_TEST_SLOTS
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
        echo "$setting must be a positive integer (SWELL_TEST_SLOTS takes precedence over DEV_TEST_SLOTS)." >&2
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
    SWELL_TURN_DIR=$turn_dir SWELL_SLOT_LOCK=${slot_lock:-} SWELL_RUN_SIZE=$run_size \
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

    exec 8>>"$(git_dir)/swell-turn.lock"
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
    exec 4>>"$(git_dir)/swell-build.lock"
    if ! flock -n 4; then
        echo "Waiting for the build in progress in $repo_root."
        flock 4 8>&- 9>&-
    fi
}

# --- check ---------------------------------------------------------------------------------
shellcheck_scripts() {
    local script own=()
    for script in "$repo_root"/scripts/*.sh; do
        [[ $script == */android-device.sh ]] || own+=("$script")
    done
    shellcheck --external-sources --source-path="$repo_root" "${own[@]}"
    # Foundation's file cannot be changed here. Its emulator half, which Swell does not use, sources two
    # files that are not here (SC1091) and shares variables with them (SC2034, SC2154). SC2013 is a matter
    # of style there.
    shellcheck --exclude=SC1091,SC2013,SC2034,SC2154 "$repo_root/scripts/android-device.sh"
}

static_checks() {
    python3 -I -B -m unittest discover --start-directory "$repo_root/scripts/tests"
    if command -v shellcheck >/dev/null; then
        shellcheck_scripts
    else
        echo "shellcheck not found; skipping shell script lint." >&2
    fi
}

# --- android -------------------------------------------------------------------------------
# Always the separate Swell Dev app: a debug-signed build under the released id would make the
# installer remove that app and its data. And always through adb with the device's serial, which
# android_select_device exports as ANDROID_SERIAL: Gradle's install and connected tasks act on every
# attached device, and uninstall the app after.

# Takes no slot and waits for no memory: whoever runs this is waiting to try the app. The subshell gives
# the build lock back before the install, and before --watch waits for a save.
android_build() {
    (
        # With &&, as set -e does not count where the caller handles a failure.
        lock_build && gradle ":app:assembleDev${1^}" "${@:2}"
    )
}

android_apk() {
    printf '%s\n' "$repo_root/app/build/outputs/apk/dev/$1/app-dev-$1.apk"
}

# Whether the path $1, as the watcher prints it, goes into devDebug.
android_is_input() {
    case ${1##*/} in
        # What editors write beside a file: swap files, backups, and new versions before their rename.
        .* | *~ | '#'*'#' | 4913 | *.tmp | *.tmp.* | *___jb_tmp___ | *___jb_old___) return 1 ;;
    esac
    case $1 in
        ./app/src/test* | ./app/src/androidTest* | ./app/src/stable*) return 1 ;;
        ./app/src/* | ./app/build.gradle.kts | ./build.gradle.kts | ./settings.gradle.kts) return 0 ;;
        ./gradle.properties | ./gradle/libs.versions.toml | ./gradle/wrapper/*) return 0 ;;
    esac
    return 1
}

# Has inotifywait print each path that changes to descriptor 5, and returns once it sees every save.
android_start_watcher() {
    local line said='' ignored=(app/build build .gradle .kotlin .idea .git)
    # Watching what a build writes could fill the pipe during one, and lose a save. inotifywait's --exclude
    # only hides such changes. Its @ leaves a directory out, but not one that is created later.
    (cd "$repo_root" && mkdir -p "${ignored[@]:0:4}")
    # Bash has it ignore Ctrl+C, but its end is what wakes a `read` that began just as Ctrl+C came.
    exec 5< <(trap - INT && cd "$repo_root" && exec inotifywait --monitor --recursive --format '%w%f' \
        --event close_write,create,delete,move "${ignored[@]/#/@./}" . 2>&1)
    android_watcher=$!
    # Bash also runs this when SIGTERM or SIGHUP ends it.
    trap 'kill "$android_watcher" 2>/dev/null || true' EXIT
    # Gradle's client exits by itself on Ctrl+C, after which bash would go on without this.
    trap 'echo; echo "Stopped watching."; exit 130' INT
    while IFS= read -r line <&5; do
        [[ $line != "Watches established." ]] || return 0
        said+=$line$'\n'
    done
    printf '%s' "$said" >&2
    echo "Could not watch the sources." >&2
    return 1
}

# Waits for a save, and for the rest of a burst, but not for long if the changes never pause. Sets changed
# to the first path. Fails once the watcher has ended.
android_wait_for_save() {
    local path limit=0 pause=()
    changed=''
    while [[ -z $changed ]] || ((SECONDS < limit)); do
        IFS= read -r "${pause[@]}" path <&5 || break
        if [[ $path != ./* ]]; then
            # The watcher's own words, such as that it can't watch a new directory.
            [[ $path == "Watching new directory "* ]] || printf '%s\n' "$path" >&2
        elif [[ -z $changed ]] && android_is_input "$path"; then
            changed=$path pause=(-t 0.3) limit=$((SECONDS + 3))
        fi
    done
    [[ -n $changed ]]
}

# Builds, and installs and opens what is new. A failure is only reported, as the next save may mend it.
android_reload() {
    local apk
    apk=$(android_apk debug)
    if ! android_build debug "$@"; then
        echo "The build failed." >&2
        return 0
    fi
    # Asks the device, as another checkout may have installed its own build since.
    if android_has_apk "$apk"; then
        echo "The device has this very app, so it is not installed again."
        # Opening it again could lose the screen that is being worked on.
        ! $opened || return 0
    else
        echo "Installing Swell Dev (debug)."
        if ! android_install "$apk"; then
            echo "The install failed." >&2
            return 0
        fi
    fi
    android_launch
    opened=true
}

# Never returns: it goes on until it is stopped.
android_watch() {
    local changed opened=false
    # Before the first build, so that a save during it counts.
    android_start_watcher
    while :; do
        # An adb server that this starts would keep the watcher's pipe open.
        android_reload "$@" 5<&-
        echo "Waiting for the next save. Ctrl+C stops."
        android_wait_for_save || break
        echo "Changed: ${changed#./}"
    done
    echo "The watcher ended, so saves are no longer seen." >&2
    exit 1
}

android() {
    local target='' type=debug watch=false gradle_args=()
    while (($#)); do
        case $1 in
            --static) type=release ;;
            --watch) watch=true ;;
            --target | --target=*)
                if [[ $1 == --target ]]; then
                    shift
                    target=${1:-}
                else
                    target=${1#--target=}
                fi
                if [[ -z $target ]]; then
                    echo "--target needs a serial, the start of one, or part of a model's name; see adb devices -l." >&2
                    return 2
                fi
                ;;
            *) gradle_args+=("$1") ;;
        esac
        (($# == 0)) || shift
    done
    if $watch && [[ $type == release ]]; then
        echo "--watch builds devDebug only; leave out --static." >&2
        return 2
    fi
    if $watch && ! command -v inotifywait >/dev/null; then
        echo "--watch needs inotifywait; install inotify-tools." >&2
        return 1
    fi
    require_toolchain
    android_select_device "$target"

    ! $watch || android_watch "${gradle_args[@]}"
    android_build "$type" "${gradle_args[@]}"
    echo "Installing Swell Dev ($type)."
    android_install "$(android_apk "$type")"
    android_launch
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
                       SWELL_VERSION_CODE and SWELL_VERSION_NAME are set
  android [--target <device>] [--static | --watch] [gradle args]
                       Build Swell Dev, install it on the device named by --target or
                       ANDROID_SERIAL, and open it. An agent has to give the whole serial. A
                       person at a terminal can also give the start of one or part of the
                       model's name, or no name to get the only phone or be asked. It sends only
                       what changed if it can, and shows the progress for a serial like <ip>:<port>.
                       --static builds the optimized devRelease, which replaces devDebug and
                       keeps its data. --watch keeps running, and builds, installs and opens
                       the app again each time a source or Gradle file is saved, until Ctrl+C.
                       It needs inotifywait (inotify-tools)

ANDROID_HOME defaults to ~/Android/Sdk. JDK 21 or newer is required.

check, test, lint and build queue for a host-wide pool of dev test slots shared with the owner's
other repos ($DEV_TURN_DIR, default $XDG_RUNTIME_DIR/dev-turn-slots-<uid>), after waiting for up to
an hour until there is memory for a build: 9 GB for a debug APK or named tests, 10 GB for anything
else, or half of a smaller machine's. android never waits for either, only for a build in progress in
this checkout. DEV_TEST_SLOTS (or SWELL_TEST_SLOTS, which wins) sets the number of slots, and
SWELL_BUILD_MEMORY_MB the memory to wait for, where 0 turns that off. WORKTREES.md has the details.
USAGE
        ;;
    *)
        echo "Unknown command: $command" >&2
        echo "Run ./scripts/dev.sh help for available commands." >&2
        exit 2
        ;;
esac
