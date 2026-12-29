"""How scripts/build-memory.py counts what a build would have."""

import fcntl
import importlib.util
import os
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.dont_write_bytecode = True

from fake_machine import JAVA, FakeMachine  # noqa: E402

SCRIPT = Path(__file__).resolve().parents[1] / "build-memory.py"
spec = importlib.util.spec_from_file_location("build_memory", SCRIPT)
memory = importlib.util.module_from_spec(spec)
sys.modules["build_memory"] = memory
spec.loader.exec_module(memory)

GB = 1024


class BuildMemoryTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        root = Path(folder.name).resolve()
        self.machine = FakeMachine(root, available_gb=12)
        self.turns = root / "turns"
        self.turns.mkdir()
        self.swell = self.machine.checkout("audio", "swell-a")
        self.fetch = self.machine.checkout("fetch", "fetch-a")
        self.other = root / "throw-a"
        self.other.mkdir()
        environment = {"SWELL_TURN_DIR": str(self.turns), "SWELL_RUN_SIZE": "light", "JAVA_HOME": str(Path(JAVA).parents[1])}
        for patch in (
            mock.patch.object(memory, "PROC", self.machine.proc),
            mock.patch.object(memory, "GRADLE_HOME", self.machine.gradle_home),
            mock.patch.dict(os.environ, environment),
        ):
            patch.start()
            self.addCleanup(patch.stop)
        for name in ("SWELL_SLOT_LOCK", "SWELL_BUILD_MEMORY_MB", "GRADLE_OPTS"):
            os.environ.pop(name, None)

    def hold(self, name: str, note: str) -> Path:
        path = self.turns / name
        file = path.open("w")
        self.addCleanup(file.close)
        fcntl.flock(file, fcntl.LOCK_EX)
        file.write(note)
        file.flush()
        return path

    def have(self, *arguments: str) -> float:
        """In GB, what a light run would have."""
        return memory.count(memory.Settings(list(arguments)), memory.needed(), memory.Logs()).have / GB

    def test_an_empty_machine_has_what_is_available(self):
        self.assertAlmostEqual(self.have(), 12, 2)

    def test_what_a_run_needs_goes_by_its_size_and_the_machines(self):
        self.assertEqual(memory.needed(), 9 * GB)
        with mock.patch.dict(os.environ, SWELL_RUN_SIZE="heavy"):
            self.assertEqual(memory.needed(), 10 * GB)
            self.machine.total_gb = 16
            self.machine.set_available(12)
            self.assertEqual(memory.needed(), 8 * GB)
        with mock.patch.dict(os.environ, SWELL_BUILD_MEMORY_MB="123"):
            self.assertEqual(memory.needed(), 123)
        with mock.patch.dict(os.environ, SWELL_BUILD_MEMORY_MB="lots"), self.assertRaises(SystemExit):
            memory.needed()

    def test_an_idle_daemon_that_the_run_will_be_given_counts(self):
        self.machine.gradle(10, 2, self.swell, self.fetch)
        self.machine.kotlin(11, 1, parent=10)
        self.assertAlmostEqual(self.have(), 15, 2)

    def test_the_apps_checkouts_are_known_by_their_projects_names(self):
        # Swell's is still `audio`, and may become `swell`.
        for name in ("audio", "swell", "fetch"):
            checkout = self.machine.checkout(name, f"named-{name}")
            (checkout / "app").mkdir()
            self.assertEqual(memory.native_root(str(checkout / "app")), checkout)
        self.assertIsNone(memory.native_root(str(self.machine.checkout("throw", "named-throw"))))

    def test_it_counts_no_more_than_the_run_may_grow_to(self):
        self.machine.gradle(10, 8, self.swell)
        self.assertAlmostEqual(self.have(), 12 + 6, 2)

    def test_a_daemon_it_may_not_be_given_does_not_count(self):
        self.machine.gradle(10, 2, self.swell, options=("-Xmx6g",))
        self.machine.gradle(12, 2, self.other)
        self.machine.gradle(14, 2)
        self.assertAlmostEqual(self.have(), 12, 2)

    def test_none_counts_for_a_run_that_picks_its_daemon_itself(self):
        self.machine.gradle(10, 2, self.swell)
        self.assertAlmostEqual(self.have("--no-daemon"), 12, 2)

    def test_a_build_under_way_has_what_it_may_still_grow_by_set_aside(self):
        self.hold("slot-1.lock", f"check in {self.fetch} since 01:02\n")
        self.machine.gradle(10, 3, self.fetch, idle=False)
        self.machine.kotlin(11, 1, parent=10)
        self.assertAlmostEqual(self.have(), 12 - (9 - 4), 2)

    def test_a_light_run_that_has_only_a_slot_yet_has_its_own_size_set_aside(self):
        self.hold("slot-1.lock", f"test (light) in {self.swell} since 01:02\n")
        self.assertAlmostEqual(self.have(), 12 - 6, 2)
        # The one idle daemon will be that run's.
        self.machine.gradle(10, 2, self.swell)
        self.assertAlmostEqual(self.have(), 12 - 6, 2)

    def test_its_own_slot_a_free_one_and_another_repos_do_not_count(self):
        own = self.hold("slot-1.lock", f"test in {self.swell} since 01:02\n")
        (self.turns / "slot-2.lock").write_text(f"test in {self.swell} since 01:02\n")
        self.hold("slot-3.lock", f"check in {self.other} since 01:02\n")
        with mock.patch.dict(os.environ, SWELL_SLOT_LOCK=str(own)):
            self.assertAlmostEqual(self.have(), 12, 2)

    def test_the_emulator_of_fetchs_tests_has_its_memory_set_aside(self):
        self.hold("slot-emulator.lock", f"e2e (built) in {self.fetch} since 01:02\n")
        self.machine.process(20, ["/sdk/emulator/qemu/linux-x86_64/qemu-system-x86_64", "-avd", "a"], 4)
        self.assertAlmostEqual(self.have(), 12 - 3, 2)


if __name__ == "__main__":
    unittest.main()
