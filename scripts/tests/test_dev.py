"""How dev.sh takes turns with the host's other repos, and what it does to a device. Gradle, adb, Java and the
machine's memory are made up, and the queue is a private one."""

import fcntl
import os
import re
import select
import shutil
import signal
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from pathlib import Path

sys.dont_write_bytecode = True

from fake_machine import FakeMachine  # noqa: E402

SCRIPTS = Path(__file__).resolve().parents[1]
PHONE = "R5CX"
EMULATOR = "emulator-5554"
DEVICES = {
    PHONE: f"{PHONE} device usb:1-1 product:one model:Slab_One device:granite transport_id:1",
    EMULATOR: f"{EMULATOR} device product:sdk_gphone64 model:sdk_gphone64 device:emu64xa transport_id:2",
    "GONE": "GONE offline transport_id:3",
}
# What the shared script takes for a sign that an agent runs it. Agents often run these tests.
AGENT_VARIABLES = ("AI_AGENT", "CLAUDECODE", "CODEX_THREAD_ID", "ANTIGRAVITY_AGENT")

# Notes its arguments and who holds the slots, and waits or fails if asked to. The app is made of its source.
FAKE_GRADLEW = """#!/usr/bin/env bash
echo "gradle $*" >> "$FAKE_LOG"
cat "$DEV_TURN_DIR"/slot-1.lock >> "$FAKE_LOG.slot" 2>/dev/null
while [[ -e $FAKE_LOG.gate ]]; do sleep 0.05; done
[[ ! -e $FAKE_LOG.broken ]] || { echo "Unresolved reference" >&2; exit 1; }
[[ ! $1 =~ ^:app:assembleDev(Debug|Release)$ ]] || {
    type=${BASH_REMATCH[1],,}
    mkdir -p "app/build/outputs/apk/dev/$type"
    { echo "$type"; cat app/src/main/Screen.kt 2>/dev/null || true; } > "app/build/outputs/apk/dev/$type/app-dev-$type.apk"
}
"""
# Prints the paths that a test writes to a named pipe.
FAKE_INOTIFYWAIT = """#!/usr/bin/env bash
echo $$ > "$FAKE_LOG.watcher"
echo "Setting up watches."
[[ -z ${FAKE_WATCHER_ERROR:-} ]] || { echo "$FAKE_WATCHER_ERROR" >&2; exit 1; }
echo "Watches established." >&2
exec cat <> "$FAKE_LOG.saves"
"""
# Notes what changes a device, with the device's serial. What it has installed is in a file.
FAKE_ADB = """#!/usr/bin/env bash
installed=$FAKE_LOG.installed
case "$1 ${2:-}" in
    "devices "*) printf 'List of devices attached\\n%s\\n' "$FAKE_DEVICES" ;;
    "help ") echo "--fastdeploy: use fast deploy" ;;
    "install "*)
        echo "$ANDROID_SERIAL $*" >> "$FAKE_LOG"
        flock -n "$FAKE_BUILD_LOCK" true || echo "the build lock is still held" >> "$FAKE_LOG"
        [[ -z ${FAKE_REFUSAL:-} ]] || { echo "$FAKE_REFUSAL" >&2; exit 1; }
        [[ ! -e $FAKE_LOG.refused ]] || { echo "INSTALL_FAILED" >&2; exit 1; }
        cp "${!#}" "$installed"
        echo Success
        ;;
    "shell pm path "*) [[ ! -e $installed ]] || echo "package:$installed"; echo asked ;;
    "shell cksum") cksum "$3" ;;
    "shell am")
        echo "$ANDROID_SERIAL $*" >> "$FAKE_LOG"
        echo "${FAKE_START:-Starting}"
        exit "${FAKE_START_CODE:-0}"
        ;;
    *) echo "$ANDROID_SERIAL $*" >> "$FAKE_LOG" ;;
esac
"""
FAKE_JAVA = """#!/usr/bin/env bash
echo "    java.specification.version = 21" >&2
"""


def executable(path: Path, text: str):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
    path.chmod(0o755)


@unittest.skipUnless(shutil.which("flock"), "without flock there are no turns")
class DevTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        self.machine = FakeMachine(self.root, available_gb=30)
        self.checkout = self.machine.checkout("swell", "checkout")
        for name in ("dev.sh", "android-device.sh", "build-memory.py"):
            executable(self.checkout / "scripts" / name, (SCRIPTS / name).read_text(encoding="utf-8"))
        shutil.copytree(SCRIPTS.parent / "gradle/wrapper", self.checkout / "gradle/wrapper")
        executable(self.checkout / "gradlew", FAKE_GRADLEW)
        subprocess.run(["git", "init", "-q", str(self.checkout)], check=True)
        executable(self.root / "bin/adb", FAKE_ADB)
        executable(self.root / "bin/java", FAKE_JAVA)
        self.turns = self.root / "turns"
        self.log = self.root / "log"
        self.env = {
            **os.environ,
            "PATH": f"{self.root / 'bin'}:{os.environ['PATH']}",
            "ANDROID_HOME": str(self.root),
            "DEV_TURN_DIR": str(self.turns),
            "DEV_TEST_SLOTS": "1",
            "GRADLE_USER_HOME": str(self.machine.gradle_home),
            "SWELL_PROC": str(self.machine.proc),
            "SWELL_POLL": "0.05",
            "FAKE_LOG": str(self.log),
            "FAKE_DEVICES": "\n".join(DEVICES.values()),
            "FAKE_BUILD_LOCK": str(self.checkout / ".git/swell-build.lock"),
        }
        for name in (*AGENT_VARIABLES, "JAVA_HOME", "ANDROID_SERIAL", "GITHUB_ACTIONS", "SWELL_TEST_SLOTS", "SWELL_BUILD_MEMORY_MB"):
            self.env.pop(name, None)

    def start(self, *args: str, **env: str) -> subprocess.Popen:
        process = subprocess.Popen(
            [str(self.checkout / "scripts/dev.sh"), *args],
            env={**self.env, **env},
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
        )
        self.addCleanup(process.stdout.close)
        self.addCleanup(process.wait)
        self.addCleanup(process.kill)
        return process

    def run_dev(self, *args: str, **env: str) -> tuple[int, str]:
        process = self.start(*args, **env)
        output, _ = process.communicate(timeout=30)
        return process.returncode, output

    def run_on_terminal(self, *args: str, keys: str = "", **env: str) -> tuple[int, str]:
        """Runs dev.sh on a terminal of its own, and types the next key each time it asks."""
        ours, theirs = os.openpty()
        self.addCleanup(os.close, ours)
        process = subprocess.Popen(
            [str(self.checkout / "scripts/dev.sh"), *args],
            env={**self.env, **env},
            stdin=theirs,
            stdout=theirs,
            stderr=theirs,
        )
        os.close(theirs)
        self.addCleanup(process.wait)
        self.addCleanup(process.kill)
        output, pending = b"", list(keys)
        deadline = time.monotonic() + 30
        while True:
            ready, _, _ = select.select([ours], [], [], max(0, deadline - time.monotonic()))
            self.assertTrue(ready, f"It took too long: {output.decode()}")
            try:
                read = os.read(ours, 4096)
            except OSError:  # Everything that had the terminal open is gone.
                read = b""
            if not read:
                return process.wait(timeout=20), output.decode().replace("\r", "")
            output += read
            if output.endswith(b"]: "):
                self.assertTrue(pending, f"It asked: {output.decode()}")
                os.write(ours, pending.pop(0).encode())

    def logged(self) -> list[str]:
        return self.log.read_text(encoding="utf-8").splitlines() if self.log.exists() else []

    def wait_until(self, condition):
        deadline = time.monotonic() + 20
        while not condition():
            self.assertLess(time.monotonic(), deadline, "It took too long.")
            time.sleep(0.02)

    def hold(self, name: str, note: str = ""):
        self.turns.mkdir(mode=0o700, exist_ok=True)
        file = (self.turns / name).open("a")
        self.addCleanup(file.close)
        fcntl.flock(file, fcntl.LOCK_EX)
        file.write(note)
        file.flush()
        return file

    def is_free(self, name: str) -> bool:
        with (self.turns / name).open("a") as file:
            try:
                fcntl.flock(file, fcntl.LOCK_EX | fcntl.LOCK_NB)
            except BlockingIOError:
                return False
            return True

    # --- Turns ---

    def test_a_build_holds_a_slot_that_says_what_runs_where(self):
        gate = Path(f"{self.log}.gate")
        gate.touch()
        self.addCleanup(gate.unlink, missing_ok=True)
        process = self.start("build", "dev", "debug")
        self.wait_until(self.logged)
        self.assertEqual(self.logged(), ["gradle :app:assembleDevDebug"])
        self.assertFalse(self.is_free("slot-1.lock"))
        self.assertTrue(self.is_free("queue.lock"), "The next run in line could not take the head of the queue.")
        note = (self.turns / "slot-1.lock").read_text(encoding="utf-8")
        self.assertRegex(note, rf"^build \(light\) in {re.escape(str(self.checkout))} since \d\d:\d\d\n$")
        self.assertEqual(self.turns.stat().st_mode & 0o777, 0o700)
        gate.unlink()
        self.assertEqual(process.wait(timeout=20), 0)
        self.assertTrue(self.is_free("slot-1.lock"))

    def test_every_heavy_command_waits_for_a_slot(self):
        slot = self.hold("slot-1.lock", "check in /elsewhere since 01:02\n")
        for command in ("test", "lint", "build"):
            with self.subTest(command):
                process = self.start(command)
                self.addCleanup(process.kill)
                self.assertIn("Waiting for a free dev test slot", process.stdout.readline())
                self.assertIn("check in /elsewhere", process.stdout.readline())
                process.kill()
                process.wait()
        self.assertEqual(self.logged(), [])
        process = self.start("lint")
        self.assertIn("Waiting", process.stdout.readline())
        slot.close()
        process.communicate(timeout=30)
        self.assertEqual(self.logged(), ["gradle spotlessCheck :app:lintDevDebug"])

    def test_it_waits_for_memory_outside_the_queue(self):
        self.machine.set_available(8.5)
        process = self.start("build")
        self.assertIn("Waiting for memory", process.stdout.readline())
        self.assertIn("8.5 GB is available", process.stdout.readline())
        self.assertEqual(sorted(path.name for path in self.turns.iterdir()), [])
        self.machine.set_available(9.5)
        process.communicate(timeout=30)
        self.assertEqual(self.logged(), ["gradle :app:assembleDevDebug"])

    def test_it_gives_the_slot_back_if_the_memory_is_gone_by_then(self):
        slot = self.hold("slot-1.lock", "check in /elsewhere since 01:02\n")
        process = self.start("build")
        self.assertIn("Waiting for a free", process.stdout.readline())
        process.stdout.readline()
        self.machine.set_available(5)
        slot.close()
        self.assertIn("giving the slot back", process.stdout.readline())
        self.assertIn("Waiting for memory", process.stdout.readline())
        self.assertTrue(self.is_free("slot-1.lock") and self.is_free("queue.lock"))
        self.machine.set_available(30)
        process.communicate(timeout=30)
        self.assertEqual(process.returncode, 0)

    def test_its_slot_says_what_runs_before_it_looks_at_the_memory_again(self):
        # Notes what the slot says at each look, and has the first one find too little.
        looks = self.root / "looks"
        executable(
            self.checkout / "scripts/build-memory.py",
            "import os, sys\n"
            "if sys.argv[1] == 'check':\n"
            f"    with open({str(looks)!r}, 'a+') as looks:\n"
            "        looks.write(open(os.environ['SWELL_SLOT_LOCK']).read())\n"
            "        looks.seek(0)\n"
            "        sys.exit(75 if len(looks.readlines()) == 1 else 0)\n",
        )
        self.hold("slot-1.lock", "check in /elsewhere since 01:02\n").close()
        code, output = self.run_dev("build")
        self.assertEqual(code, 0, output)
        note = rf"build \(light\) in {re.escape(str(self.checkout))} since \d\d:\d\d\n"
        self.assertRegex(looks.read_text(encoding="utf-8"), rf"^({note}){{2}}$")

    def test_the_number_of_slots_must_be_one(self):
        self.assertEqual(self.run_dev("lint", DEV_TEST_SLOTS="none")[0], 2)
        self.assertEqual(self.run_dev("lint", DEV_TEST_SLOTS="none", SWELL_TEST_SLOTS="1")[0], 0)

    # --- Commands ---

    def test_named_tests_are_light_and_all_of_them_are_not(self):
        self.run_dev("test", "AppMetadata", "Other.name", "--info")
        self.run_dev("test", "AppMetadata")
        self.run_dev("test")
        self.assertEqual(
            self.logged(),
            [
                "gradle :app:testDevDebugUnitTest --tests *AppMetadata* --tests *Other.name* --info",
                "gradle :app:testDevDebugUnitTest --tests *AppMetadata*",
                "gradle :app:testDevDebugUnitTest",
            ],
        )
        notes = Path(f"{self.log}.slot").read_text(encoding="utf-8").splitlines()
        self.assertEqual(["(light)" in note for note in notes], [False, True, False])

    def test_build_takes_the_channels_and_types_there_are(self):
        self.assertEqual(self.run_dev("build", "stable", "release", "--info")[0], 0)
        self.assertEqual(self.logged(), ["gradle :app:assembleStableRelease --info"])
        self.run_dev("build", "--info")
        self.run_dev("build", "stable", "--info")
        self.assertEqual(self.logged()[1:], ["gradle :app:assembleDevDebug --info", "gradle :app:assembleStableDebug --info"])
        self.assertEqual(self.run_dev("build", "preview")[0], 2)
        self.assertEqual(self.run_dev("build", "dev", "fast")[0], 2)

    # --- android ---
    # Foundation tests the shared script itself. These are about how dev.sh uses it.

    def apk(self, build_type: str = "debug") -> str:
        return str(self.checkout / f"app/build/outputs/apk/dev/{build_type}/app-dev-{build_type}.apk")

    def steps(self, serial: str = PHONE) -> list[str]:
        """What a run that goes well does."""
        return [
            "gradle :app:assembleDevDebug",
            f"{serial} install -r -t --fastdeploy {self.apk()}",
            f"{serial} shell am start -n org.iloni.swell.dev/org.iloni.swell.MainActivity",
        ]

    def test_android_neither_queues_nor_waits_for_memory(self):
        self.hold("queue.lock")
        self.hold("slot-1.lock")
        self.machine.set_available(1)
        code, output = self.run_dev("android", "--target", PHONE)
        self.assertEqual(code, 0, output)
        # The fake adb would also have noted a build lock that is still held.
        self.assertEqual(self.logged(), self.steps())

    def test_android_static_installs_the_optimized_dev_app(self):
        code, output = self.run_dev("android", "--static", f"--target={PHONE}")
        self.assertEqual(code, 0, output)
        self.assertEqual(self.logged()[0], "gradle :app:assembleDevRelease")
        self.assertEqual(self.logged()[1], f"{PHONE} install -r -t --fastdeploy {self.apk('release')}")

    def test_android_picks_nothing_for_an_agent(self):
        code, output = self.run_dev("android", FAKE_DEVICES=DEVICES[PHONE])
        self.assertEqual(code, 1, output)
        self.assertIn(f"{PHONE} (Slab_One)", output)
        for name in AGENT_VARIABLES:
            with self.subTest(name):
                code, output = self.run_on_terminal("android", FAKE_DEVICES=DEVICES[PHONE], **{name: "1"})
                self.assertEqual(code, 1, output)
                self.assertIn("--target", output)
        self.assertEqual(self.logged(), [])

    def test_android_takes_the_phone_for_a_person_and_leaves_the_emulator(self):
        code, output = self.run_on_terminal("android")
        self.assertEqual(code, 0, output)
        self.assertIn(f"Using {PHONE} (Slab_One).", output)
        self.assertEqual(self.logged(), self.steps())

    def test_android_asks_a_person_before_it_takes_an_emulator(self):
        code, output = self.run_on_terminal("android", keys="\x04", FAKE_DEVICES=DEVICES[EMULATOR])
        self.assertEqual(code, 1, output)
        self.assertEqual(self.logged(), [])
        code, output = self.run_on_terminal("android", keys="1", FAKE_DEVICES=DEVICES[EMULATOR])
        self.assertEqual(code, 0, output)
        self.assertEqual(self.logged(), self.steps(EMULATOR))

    def test_android_takes_part_of_a_name(self):
        for args, env in ((("--target", "slab"), {}), (("--target=R5",), {}), ((), {"ANDROID_SERIAL": "Slab One"})):
            with self.subTest(args=args, env=env):
                self.log.unlink(missing_ok=True)
                code, output = self.run_on_terminal("android", *args, **env)
                self.assertEqual(code, 0, output)
                self.assertEqual(self.logged(), self.steps())

    def test_android_prefers_the_target_to_the_environment(self):
        self.assertEqual(self.run_dev("android", "--target", PHONE, ANDROID_SERIAL=EMULATOR)[0], 0)
        self.assertEqual(self.logged(), self.steps())

    def test_android_builds_nothing_without_a_device_that_is_ready(self):
        for args, code in ((("--target", "GONE"), 1), (("--target", "other"), 1), (("--target",), 2), (("--target=",), 2)):
            with self.subTest(args):
                # An empty name must not fall back to this one.
                self.assertEqual(self.run_dev("android", *args, ANDROID_SERIAL=PHONE)[0], code)
        self.assertEqual(self.logged(), [])

    def test_android_fails_and_opens_nothing_if_the_install_fails(self):
        said = "adb: failed to install: INSTALL_FAILED_UPDATE_INCOMPATIBLE"
        code, output = self.run_dev("android", "--target", PHONE, FAKE_REFUSAL=said)
        self.assertEqual(code, 1, output)
        self.assertIn(said, output)
        self.assertIn("NOT installed", output)
        self.assertFalse(any("am start" in line for line in self.logged()), "It opened the app after all.")

    def test_android_says_if_the_app_does_not_open(self):
        for said, exit_code in (("Error: Activity class does not exist.", "0"), ("device 'R5CX' not found", "1")):
            with self.subTest(said):
                code, output = self.run_dev("android", "--target", PHONE, FAKE_START=said, FAKE_START_CODE=exit_code)
                self.assertEqual(code, 0, "It is installed, which is what the command is for.")
                self.assertIn(said, output)
                self.assertIn("did not open", output)

    # --- android --watch ---

    def watch(self, *args: str, **env: str) -> subprocess.Popen:
        """Starts it with a watcher that sees what [save] says, unless [env] has another PATH."""
        executable(self.root / "bin/inotifywait", FAKE_INOTIFYWAIT)
        os.mkfifo(f"{self.log}.saves")
        # Open for both, so that neither side waits for the other.
        self.saves = open(f"{self.log}.saves", "r+b", buffering=0)
        self.addCleanup(self.saves.close)
        return self.start_watch(*args, **env)

    def start_watch(self, *args: str, **env: str) -> subprocess.Popen:
        process = subprocess.Popen(
            [str(self.checkout / "scripts/dev.sh"), "android", "--watch", "--target", PHONE, *args],
            env={**self.env, **env},
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            # A group of its own gets Ctrl+C, which it would ignore if whoever runs the tests does.
            start_new_session=True,
            preexec_fn=lambda: signal.signal(signal.SIGINT, signal.SIG_DFL),
        )

        def stop():
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass

        # Ends a test that would otherwise wait for a line forever.
        limit = threading.Timer(30, stop)
        limit.start()
        self.addCleanup(process.stdout.close)
        self.addCleanup(process.wait)
        self.addCleanup(stop)
        self.addCleanup(limit.cancel)
        return process

    def until(self, process: subprocess.Popen, text: str = "Waiting for the next save") -> str:
        output = ""
        for line in process.stdout:
            output += line
            if text in line:
                return output
        self.fail(f"It ended without {text!r}: {output}")

    def write_screen(self, text: str):
        screen = self.checkout / "app/src/main/Screen.kt"
        screen.parent.mkdir(parents=True, exist_ok=True)
        screen.write_text(text, encoding="utf-8")

    def save(self, *paths: str):
        self.saves.write("".join(f"./{path}\n" for path in paths).encode())

    def watched_by(self, process: subprocess.Popen) -> set[int]:
        """The inodes that the real inotifywait of [process] watches."""
        children = Path(f"/proc/{process.pid}/task/{process.pid}/children").read_text(encoding="utf-8").split()
        infos = [info.read_text(encoding="utf-8") for pid in children for info in Path("/proc", pid, "fdinfo").iterdir()]
        return {int(inode, 16) for info in infos for inode in re.findall(r"^inotify wd:\S+ ino:(\S+)", info, re.M)}

    def assert_watcher_ends(self):
        pid = Path(f"{self.log}.watcher").read_text(encoding="utf-8").strip()
        self.wait_until(lambda: not Path("/proc", pid).exists())

    def test_watch_builds_installs_and_opens_once_for_a_burst_of_saves(self):
        self.hold("queue.lock")
        self.hold("slot-1.lock")
        process = self.watch("--offline")
        self.until(process)
        steps = [f"{self.steps()[0]} --offline", *self.steps()[1:]]
        self.assertEqual(self.logged(), steps)
        self.write_screen("new")
        self.save("app/src/main/Screen.kt", "app/src/main/Other.kt", "gradle/libs.versions.toml")
        self.assertIn("Changed: app/src/main/Screen.kt\n", self.until(process))
        self.assertEqual(self.logged(), steps * 2)

    def test_watch_holds_no_build_lock_while_it_waits(self):
        process = self.watch()
        self.until(process)
        lock = str(self.checkout / ".git/swell-build.lock")
        self.assertEqual(subprocess.run(["flock", "-n", lock, "true"]).returncode, 0)

    def test_watch_counts_a_save_during_a_build(self):
        gate = Path(f"{self.log}.gate")
        gate.touch()
        self.addCleanup(gate.unlink, missing_ok=True)
        process = self.watch()
        self.wait_until(self.logged)
        self.save("app/src/main/Screen.kt")
        gate.unlink()
        self.until(process)
        self.assertIn("Changed: app/src/main/Screen.kt", self.until(process))

    def test_watch_goes_on_after_a_failed_build(self):
        process = self.watch()
        self.until(process)
        broken = Path(f"{self.log}.broken")
        broken.touch()
        self.write_screen("new")
        self.save("app/src/main/Screen.kt")
        self.assertIn("The build failed.", self.until(process))
        self.assertEqual(self.logged(), [*self.steps(), self.steps()[0]])
        broken.unlink()
        self.save("app/src/main/Screen.kt")
        self.until(process)
        self.assertEqual(self.logged()[4:], self.steps())

    def test_watch_goes_on_after_a_failed_install_and_tries_the_same_app_again(self):
        refused = Path(f"{self.log}.refused")
        refused.touch()
        process = self.watch()
        self.assertIn("The install failed.", self.until(process))
        self.assertFalse(any("am start" in line for line in self.logged()))
        refused.unlink()
        self.log.unlink()
        self.save("app/src/main/Screen.kt")
        self.until(process)
        self.assertEqual(self.logged(), self.steps())

    def test_watch_does_not_install_the_same_app_again(self):
        process = self.watch()
        self.until(process)
        self.save("app/src/main/Screen.kt")
        self.assertIn("not installed again", self.until(process))
        self.assertEqual(self.logged(), [*self.steps(), self.steps()[0]])

    def test_watch_opens_an_app_that_the_device_already_has(self):
        self.assertEqual(self.run_dev("android", "--target", PHONE)[0], 0)
        self.log.unlink()
        self.until(self.watch())
        self.assertEqual(self.logged(), [self.steps()[0], self.steps()[2]])

    def test_watch_installs_again_what_another_checkout_replaced(self):
        process = self.watch()
        self.until(process)
        Path(f"{self.log}.installed").write_text("another build", encoding="utf-8")
        self.save("app/src/main/Screen.kt")
        self.until(process)
        self.assertEqual(self.logged(), self.steps() * 2)

    def test_watch_passes_on_what_the_watcher_complains_about(self):
        process = self.watch()
        self.until(process)
        self.saves.write(b"Watching new directory ./app/src/new/\nCouldn't watch new directory ./app/src/new/\n")
        self.save("app/src/main/Screen.kt")
        output = self.until(process)
        self.assertIn("Couldn't watch new directory", output)
        self.assertNotIn("Watching new directory", output)

    def test_watch_builds_although_the_changes_never_pause(self):
        process = self.watch()
        self.until(process)
        self.save("app/src/main/Screen.kt")
        ended = threading.Event()

        def keep_writing():
            while not ended.wait(0.05):
                self.save("docs/spec.md")

        writer = threading.Thread(target=keep_writing)
        writer.start()
        try:
            self.until(process)
        finally:
            ended.set()
            writer.join()
        self.assertEqual(self.logged().count("gradle :app:assembleDevDebug"), 2)

    def test_watch_ends_with_its_watcher(self):
        for number in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP):
            with self.subTest(number):
                Path(f"{self.log}.saves").unlink(missing_ok=True)
                process = self.watch()
                self.until(process)
                if number == signal.SIGINT:
                    os.killpg(process.pid, number)
                    self.until(process, "Stopped watching.")
                    self.assertEqual(process.wait(timeout=20), 130)
                else:
                    # Only to the script, which has to end the watcher. Again until it does, as bash misses
                    # one that comes just before it starts to wait.
                    self.wait_until(lambda: process.poll() is not None or process.send_signal(number))
                    self.assertEqual(process.wait(timeout=20), -number)
                self.assert_watcher_ends()

    def test_watch_can_be_stopped_during_a_build(self):
        gate = Path(f"{self.log}.gate")
        gate.touch()
        self.addCleanup(gate.unlink, missing_ok=True)
        process = self.watch()
        self.wait_until(self.logged)
        os.killpg(process.pid, signal.SIGINT)
        self.until(process, "Stopped watching.")
        self.assertEqual(process.wait(timeout=20), 130)
        self.assertEqual(self.logged(), self.steps()[:1])
        self.assert_watcher_ends()

    def test_watch_stops_if_the_watcher_does(self):
        process = self.watch()
        self.until(process)
        os.kill(int(Path(f"{self.log}.watcher").read_text(encoding="utf-8")), signal.SIGTERM)
        self.until(process, "The watcher ended")
        self.assertEqual(process.wait(timeout=20), 1)

    def test_watch_builds_nothing_if_it_cannot_watch(self):
        process = self.watch(FAKE_WATCHER_ERROR="upper limit on inotify watches reached")
        self.assertIn("upper limit", self.until(process, "Could not watch"))
        self.assertEqual(process.wait(timeout=20), 1)
        self.assertEqual(self.logged(), [])

    def test_watch_does_not_go_with_static(self):
        code, output = self.run_dev("android", "--watch", "--static", "--target", PHONE)
        self.assertEqual(code, 2, output)
        self.assertIn("--static", output)
        self.assertEqual(self.logged(), [])

    def test_watch_says_that_it_needs_inotifywait(self):
        # Only what the script needs until then.
        for name in ("bash", "dirname"):
            (self.root / "few").mkdir(exist_ok=True)
            (self.root / "few" / name).symlink_to(shutil.which(name))
        code, output = self.run_dev("android", "--watch", "--target", PHONE, PATH=str(self.root / "few"))
        self.assertEqual(code, 1, output)
        self.assertIn("install inotify-tools", output)

    @unittest.skipUnless(shutil.which("inotifywait"), "inotifywait is not installed")
    def test_watch_sees_only_what_goes_into_the_app(self):
        others = (
            "app/build/generated/Made.kt",
            "build/reports/problems.html",
            ".git/index.new",
            ".gradle/state",
            "docs/spec.md",
            "app/schemas/2.json",
            "app/src/test/ScreenTest.kt",
            "app/src/main/.Screen.kt.swp",
            "app/src/main/Screen.kt~",
            "app/src/main/4913",
            "app/src/main/Screen.kt.tmp.12.ab",
        )
        # A package may be called build, unlike the directory with a build's output.
        inputs = ("app/src/main/build/Screen.kt", "app/src/dev/new.xml", "app/build.gradle.kts", "gradle/libs.versions.toml")
        for path in (*others, *inputs):
            (self.checkout / path).parent.mkdir(parents=True, exist_ok=True)
        process = self.start_watch()
        self.until(process)
        watched = self.watched_by(process)
        for path in ("app/src/main", "gradle"):
            self.assertIn((self.checkout / path).stat().st_ino, watched)
        # A build's many files would fill the pipe while nobody reads it.
        for path in ("app/build", "app/build/generated", "build", ".git", ".gradle", ".kotlin"):
            self.assertNotIn((self.checkout / path).stat().st_ino, watched, path)
        for path in inputs:
            with self.subTest(path):
                # Seen in this order, so any of the others would be the one it names.
                for other in others:
                    (self.checkout / other).write_text(path, encoding="utf-8")
                # As many editors save: a new file takes the old one's place.
                new = self.checkout / f"{path}.tmp"
                new.write_text(path, encoding="utf-8")
                new.replace(self.checkout / path)
                self.assertIn(f"Changed: {path}\n", self.until(process))
        self.assertEqual(self.logged().count("gradle :app:assembleDevDebug"), 1 + len(inputs))


if __name__ == "__main__":
    unittest.main()
