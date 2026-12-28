"""How dev.sh takes turns with the host's other repos, and what it does to a device. Gradle, adb, Java and the
machine's memory are made up, and the queue is a private one."""

import fcntl
import os
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path

sys.dont_write_bytecode = True

from fake_machine import FakeMachine  # noqa: E402

SCRIPTS = Path(__file__).resolve().parents[1]
PHONE = "R5CX"
NETWORK_PHONE = "192.0.2.7:5555"

# Notes its arguments and who holds the slots, and waits if asked to.
FAKE_GRADLEW = """#!/usr/bin/env bash
echo "gradle $*" >> "$FAKE_LOG"
cat "$DEV_TURN_DIR"/slot-1.lock >> "$FAKE_LOG.slot" 2>/dev/null
while [[ -e $FAKE_LOG.gate ]]; do sleep 0.05; done
"""
FAKE_ADB = f"""#!/usr/bin/env bash
if [[ $1 == devices ]]; then
    printf 'List of devices attached\\n{PHONE}\\tdevice\\nemulator-5554\\tdevice\\n{NETWORK_PHONE}\\tdevice\\nGONE\\toffline\\n'
elif [[ $1 == install ]]; then
    echo "adb for $ANDROID_SERIAL: $*" >> "$FAKE_LOG"
    [[ -z ${{FAKE_SAID:-}} ]] || echo "$FAKE_SAID" >&2
    # Ends at once, as adb does. Bash alone goes on if the signal comes just as its sleep ends.
    trap 'trap - INT; kill -INT $$' INT
    # Until everything has been sent, if ss has anything to say.
    while [[ -s $FAKE_LOG.sent ]]; do sleep 0.05; done
    # The reader still has to print what it saw last.
    sleep 0.3
    [[ ${{FAKE_INSTALL_CODE:-0}} != 0 ]] || echo Success
    exit "${{FAKE_INSTALL_CODE:-0}}"
else
    echo "adb $*" >> "$FAKE_LOG"
    [[ $* != *"am start"* ]] || {{ echo "${{FAKE_START:-Starting}}"; exit "${{FAKE_START_CODE:-0}}"; }}
fi
"""
# Each call takes the next line of the file: how many bytes the device has confirmed on two connections.
FAKE_SS = """#!/usr/bin/env bash
echo "ss $*" >> "$FAKE_LOG.ss"
echo "$PPID" >> "$FAKE_LOG.reader"
read -r one two < "$FAKE_LOG.sent" || exit 1
echo "0 0 192.0.2.1:40000 192.0.2.7:5555 cubic bytes_sent:99999999 bytes_acked:$one segs_out:9"
echo "0 0 192.0.2.1:40002 192.0.2.7:5555 cubic bytes_acked:$two"
[[ -e $FAKE_LOG.hold ]] || sed -i 1d "$FAKE_LOG.sent"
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
        self.checkout = self.machine.checkout("audio", "checkout")
        for name in ("dev.sh", "build-memory.py"):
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
            "AUDIO_PROC": str(self.machine.proc),
            "AUDIO_POLL": "0.05",
            "FAKE_LOG": str(self.log),
        }
        for name in ("JAVA_HOME", "ANDROID_SERIAL", "INSTALL_STEP", "GITHUB_ACTIONS", "AUDIO_TEST_SLOTS", "AUDIO_BUILD_MEMORY_MB"):
            self.env.pop(name, None)

    def start(self, *args: str, new_session: bool = False, **env: str) -> subprocess.Popen:
        process = subprocess.Popen(
            [str(self.checkout / "scripts/dev.sh"), *args],
            env={**self.env, **env},
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            start_new_session=new_session,
        )
        self.addCleanup(process.stdout.close)
        self.addCleanup(process.wait)
        self.addCleanup(process.kill)
        return process

    def run_dev(self, *args: str, **env: str) -> tuple[int, str]:
        process = self.start(*args, **env)
        output, _ = process.communicate(timeout=30)
        return process.returncode, output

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
            "        looks.write(open(os.environ['AUDIO_SLOT_LOCK']).read())\n"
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
        self.assertEqual(self.run_dev("lint", DEV_TEST_SLOTS="none", AUDIO_TEST_SLOTS="1")[0], 0)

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

    def test_android_neither_queues_nor_waits_for_memory(self):
        self.hold("queue.lock")
        self.hold("slot-1.lock")
        self.machine.set_available(1)
        code, output = self.run_dev("android", "--target", PHONE)
        self.assertEqual(code, 0, output)
        apk = self.checkout / "app/build/outputs/apk/dev/debug/app-dev-debug.apk"
        self.assertEqual(
            self.logged(),
            [
                "gradle :app:assembleDevDebug",
                f"adb for {PHONE}: install -r {apk}",
                f"adb -s {PHONE} shell am start -n org.iloni.audio.dev/org.iloni.audio.MainActivity",
            ],
        )

    def test_android_static_installs_the_optimized_dev_app(self):
        self.assertEqual(self.run_dev("android", "--static", f"--target={PHONE}")[0], 0)
        self.assertEqual(self.logged()[0], "gradle :app:assembleDevRelease")
        self.assertTrue(self.logged()[1].endswith("/dev/release/app-dev-release.apk"))

    def test_android_does_nothing_without_a_connected_device_by_name(self):
        for args, code in (((), 1), (("--target", "GONE"), 1), (("--target", "R5"), 1), (("--target",), 2), (("--target=",), 2)):
            with self.subTest(args):
                self.assertEqual(self.run_dev("android", *args)[0], code)
        self.assertEqual(self.logged(), [])
        self.assertEqual(self.run_dev("android", ANDROID_SERIAL=PHONE)[0], 0)

    def test_android_fails_if_the_app_does_not_open(self):
        for said, exit_code in (("Error: Activity class does not exist.", "0"), ("device 'R5CX' not found", "1")):
            with self.subTest(said):
                code, output = self.run_dev("android", "--target", PHONE, FAKE_START=said, FAKE_START_CODE=exit_code)
                self.assertEqual(code, 1)
                self.assertIn(said, output)

    # --- The progress of an install ---

    def sending(self, *percents: int, size: int = 18_000_000):
        """An app of that size, of which ss finds these percentages confirmed, one at each look."""
        apk = self.checkout / "app/build/outputs/apk/dev/debug/app-dev-debug.apk"
        apk.parent.mkdir(parents=True, exist_ok=True)
        with apk.open("wb") as file:
            file.truncate(size)
        executable(self.root / "bin/ss", FAKE_SS)
        # The connection has carried 7000 bytes before. A little more than the app itself is sent.
        sent = [7000, *(7000 + size * percent // 100 + 100 for percent in percents)]
        Path(f"{self.log}.sent").write_text("".join(f"{count - 1000} 1000\n" for count in sent), encoding="utf-8")

    def progress(self, output: str) -> list[str]:
        return [line for line in output.splitlines() if "Sending" in line]

    def test_an_install_over_the_network_says_how_much_has_arrived(self):
        self.sending(3, 12, 14, 45, 100)
        code, output = self.run_dev("android", "--target", NETWORK_PHONE)
        self.assertEqual(code, 0, output)
        self.assertEqual(self.progress(output), [f"Sending the app: {percent}% of 18 MB" for percent in (10, 45, 100)])
        self.assertIn("Success", output.splitlines())
        self.assertIn(f"adb for {NETWORK_PHONE}: install -r ", self.logged()[1])
        looks = Path(f"{self.log}.ss").read_text(encoding="utf-8").splitlines()
        self.assertEqual(set(looks), {f"ss -tniH dst {NETWORK_PHONE}"})

    def test_the_steps_of_the_progress_can_be_smaller(self):
        self.sending(3, 4, 4, 6)
        _, output = self.run_dev("android", "--target", NETWORK_PHONE, INSTALL_STEP="1")
        self.assertEqual(self.progress(output), [f"Sending the app: {percent}% of 18 MB" for percent in (3, 4, 6)])

    def test_the_progress_ends_at_100_if_more_than_the_app_was_sent(self):
        self.sending(45, 103, 110)
        # The reader stops looking at 100%, so the last look is left.
        process = self.start("android", "--target", NETWORK_PHONE)
        lines = []
        while not lines or "100%" not in lines[-1]:
            lines.append(process.stdout.readline())
            self.assertTrue(lines[-1], lines)
        Path(f"{self.log}.sent").write_text("", encoding="utf-8")
        rest, _ = process.communicate(timeout=30)
        self.assertEqual(self.progress("".join(lines) + rest), [f"Sending the app: {p}% of 18 MB" for p in (45, 100)])

    def test_what_adb_says_is_not_held_back(self):
        self.sending(45)
        Path(f"{self.log}.hold").touch()
        process = self.start("android", "--target", NETWORK_PHONE, new_session=True, FAKE_SAID="adb: a warning")
        self.addCleanup(self.kill_group, process.pid)
        self.assertIn("Installing", process.stdout.readline())
        self.assertEqual(process.stdout.readline(), "adb: a warning\n")
        self.assertIsNone(process.poll())

    def test_a_terminal_shows_the_progress_in_one_line(self):
        self.sending(3, 45, 97)
        ours, theirs = os.openpty()
        self.addCleanup(os.close, ours)
        process = subprocess.Popen(
            [str(self.checkout / "scripts/dev.sh"), "android", "--target", NETWORK_PHONE],
            env=self.env,
            stdin=subprocess.DEVNULL,
            stdout=theirs,
            stderr=theirs,
        )
        os.close(theirs)
        output = b""
        while True:
            try:
                output += os.read(ours, 4096)
            except OSError:  # Everything that had the terminal open is gone.
                break
        self.assertEqual(process.wait(timeout=20), 0)
        lines = "".join(f"\r\x1b[KSending the app: {percent}% of 18 MB. " for percent in (3, 45, 97))
        self.assertIn(f"{lines}Success\r\n", output.decode())

    def test_there_is_no_progress_over_usb_or_when_it_cannot_be_read(self):
        self.sending(45)
        # adb is not to wait for looks that never come.
        Path(f"{self.log}.sent").write_text("", encoding="utf-8")
        code, output = self.run_dev("android", "--target", PHONE)
        self.assertEqual((code, self.progress(output)), (0, []), output)
        self.assertFalse(Path(f"{self.log}.ss").exists())

        for ss in ("exit 1", "echo nonsense", "kill -9 $PPID"):
            with self.subTest(ss):
                executable(self.root / "bin/ss", f"#!/usr/bin/env bash\n{ss}\n")
                code, output = self.run_dev("android", "--target", NETWORK_PHONE)
                self.assertEqual((code, self.progress(output)), (0, []), output)
                self.assertIn("Success", output.splitlines())

    def test_it_installs_without_ss(self):
        # A PATH with everything these scripts need, but not ss.
        tools = self.root / "tools"
        tools.mkdir()
        for name in ("bash", "env", "git", "flock", "awk", "grep", "dirname", "cat", "stat", "sleep"):
            (tools / name).symlink_to(shutil.which(name))
        code, output = self.run_dev("android", "--target", NETWORK_PHONE, PATH=f"{self.root / 'bin'}:{tools}")
        self.assertEqual((code, self.progress(output)), (0, []), output)
        self.assertIn(f"adb for {NETWORK_PHONE}: install -r ", self.logged()[1])

    def test_a_failed_install_keeps_its_status_and_message(self):
        said = "adb: failed to install: INSTALL_FAILED_UPDATE_INCOMPATIBLE"
        for serial in (PHONE, NETWORK_PHONE):
            with self.subTest(serial):
                self.log.unlink(missing_ok=True)
                self.sending(45)
                if serial == PHONE:
                    Path(f"{self.log}.sent").unlink()
                code, output = self.run_dev("android", "--target", serial, FAKE_SAID=said, FAKE_INSTALL_CODE="7")
                self.assertEqual(code, 7, output)
                self.assertEqual(output.splitlines().count(said), 1)
                self.assertFalse(any("am start" in line for line in self.logged()), "It opened the app after all.")

    def test_cancelling_ends_adb_and_the_reader(self):
        for number in (signal.SIGINT, signal.SIGTERM):
            with self.subTest(number):
                for name in ("adb", "reader"):
                    Path(f"{self.log}.{name}").unlink(missing_ok=True)
                self.sending(45)
                hold = Path(f"{self.log}.hold")
                hold.touch()
                self.addCleanup(hold.unlink, missing_ok=True)
                process = self.start("android", "--target", NETWORK_PHONE, new_session=True)
                self.addCleanup(self.kill_group, process.pid)
                reader = Path(f"{self.log}.reader")
                # The second look is from the loop, so the reader is well on its way.
                self.wait_until(lambda: reader.exists() and len(reader.read_text(encoding="utf-8").splitlines()) > 1)
                os.killpg(process.pid, number)
                process.wait(timeout=20)
                self.assertNotEqual(process.returncode, 0)
                self.wait_until(lambda: not self.group_runs(process.pid))

    def kill_group(self, group: int):
        if self.group_runs(group):
            os.killpg(group, signal.SIGKILL)

    def group_runs(self, group: int) -> bool:
        try:
            os.killpg(group, 0)
        except ProcessLookupError:
            return False
        return True


if __name__ == "__main__":
    unittest.main()
