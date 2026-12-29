"""Whether this machine has the memory for one more Swell build, for `./scripts/dev.sh`.

    build-memory.py wait <seconds waited before> <command> [its arguments]
    build-memory.py check <command> [its arguments]

SWELL_TURN_DIR is the shared queue's directory, and SWELL_SLOT_LOCK the slot this run holds, if any.
SWELL_RUN_SIZE is `light` for a run that dev.sh knows to need less.
`wait` returns once there is enough, and gives up with status 1 after LIMIT. `check` looks once, and
answers with status 75 if there is not. WORKTREES.md says when dev.sh calls which.

A build needs what it grows to, and a margin (LIGHT, HEAVY). Counted towards that is what is
available, and what an idle Gradle daemon holds that the run will be given, since its build grows into
that memory instead of asking for more. Builds of Swell and of Fetch, whose daemons have the same
settings, have what they may still grow by set aside, and so has the emulator of Fetch's end-to-end runs.

It only looks, and never stops a daemon. What cannot be read or is not recognized counts as taken.
Without /proc/meminfo there is no check at all.
"""

import os
import re
import shlex
import shutil
import sys
import time
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PROC = Path(os.environ.get("SWELL_PROC") or "/proc")
GRADLE_HOME = Path(os.environ.get("GRADLE_USER_HOME") or Path.home() / ".gradle")


@dataclass(frozen=True)
class Size:
    """What a build needs with nothing to take over, and how much of that it may come to hold, in MB."""

    need: int
    run: int


# The host's numbers for a native Android build (orchestrator's place.py keeps 9 GB free for one). They
# are Fetch's, which has the same JVM options and a larger app, so Swell stays within them.
LIGHT = Size(9 * 1024, 6 * 1024)
HEAVY = Size(10 * 1024, 9 * 1024)
# What dev.sh of either app puts after the command in the note of a light run's slot.
LIGHT_MARK = "(light)"
# Fetch marks its emulator's turn with this lock beside the slots.
EMULATOR_LOCK = "slot-emulator.lock"
EMULATOR_MB = 7 * 1024
# A smaller machine never has that much. Its builds make do with half of it.
MAX_SHARE = 0.5

# Seconds.
POLL = float(os.environ.get("SWELL_POLL") or 2)
REMIND = 5 * 60
LIMIT = 60 * 60

NOT_ENOUGH = 75


def gb(megabytes: float) -> str:
    return f"{megabytes / 1024:.1f}"


def memory_mb(file: str, field: str) -> int | None:
    """What the kernel's [file] under /proc says of [field]."""
    try:
        match = re.search(rf"^{field}:\s+(\d+) kB", (PROC / file).read_text(), re.MULTILINE)
    except OSError:
        return None
    return int(match[1]) // 1024 if match else None


# --- Processes ------------------------------------------------------------------------------


@dataclass
class Process:
    pid: int
    parent: int
    args: list[str]

    @property
    def memory(self) -> int:
        """In MB, without its files in memory, which count as available already."""
        return memory_mb(f"{self.pid}/status", "RssAnon") or 0

    @property
    def is_kotlin_daemon(self) -> bool:
        return any(argument.endswith(".daemon.KotlinCompileDaemon") for argument in self.args)


def own_processes() -> list[Process]:
    found = []
    for directory in PROC.iterdir():
        if not directory.name.isdigit():
            continue
        try:
            if directory.stat().st_uid != os.getuid():
                continue
            parent = int((directory / "stat").read_text().rpartition(")")[2].split()[1])
            args = (directory / "cmdline").read_bytes().decode(errors="replace").rstrip("\0").split("\0")
        except (OSError, IndexError, ValueError):
            continue
        found.append(Process(int(directory.name), parent, args))
    return found


def native_root(directory: str) -> Path | None:
    """The checkout of Swell or Fetch that [directory] is in. Swell's project is still named `audio` (settings.gradle.kts)."""
    path = Path(directory)
    for candidate in (path, *path.parents):
        try:
            if re.search(r'^rootProject\.name = "(audio|swell|fetch)"', (candidate / "settings.gradle.kts").read_text(), re.M):
                return candidate.resolve()
        except OSError:
            continue
    return None


# --- Gradle's daemons -----------------------------------------------------------------------

MARK = re.compile(
    rb"DaemonRegistryUpdater\] Marking the daemon as (busy|idle)"
    rb"|DefaultIncomingConnectionHandler\] Received command: Build\{id=[^,]*, currentDir=(.*)\}\."
)


@dataclass
class Daemon:
    process: Process
    children: list[Process]
    is_idle: bool
    # Where the builds it was asked for were started, the last one at the end.
    directories: list[str]

    @property
    def root(self) -> Path | None:
        """The native checkout it builds, or built last."""
        return native_root(self.directories[-1]) if self.directories else None

    @property
    def is_native(self) -> bool:
        """Whether only Swell and Fetch have used it. A checkout that is gone has no use for it now."""
        return bool(self.directories) and all(native_root(name) or not Path(name).exists() for name in self.directories)

    def memory(self, with_kotlin: bool = True) -> int:
        """What it and all it started hold, in MB."""
        holders = [child for child in self.children if with_kotlin or not child.is_kotlin_daemon]
        return sum(process.memory for process in (self.process, *holders))


def descendants(process: Process, processes: list[Process]) -> list[Process]:
    children = [other for other in processes if other.parent == process.pid]
    return children + [below for child in children for below in descendants(child, processes)]


class Logs:
    """What the daemons' logs say, each read on from where the last look ended: they grow to many megabytes."""

    def __init__(self):
        self.read: dict[Path, tuple[int, bool, list[str]]] = {}

    def state(self, file: Path) -> tuple[bool, list[str]]:
        offset, is_idle, directories = self.read.get(file, (0, False, []))
        try:
            with file.open("rb") as log:
                log.seek(offset)
                text = log.read()
        except OSError:
            return False, directories
        text = text[: text.rfind(b"\n") + 1]
        for state, directory in MARK.findall(text):
            if state:
                is_idle = state == b"idle"
            else:
                name = directory.decode(errors="replace")
                directories = [other for other in directories if other != name] + [name]
        self.read[file] = (offset + len(text), is_idle, directories)
        return is_idle, directories


def daemons(processes: list[Process], logs: Logs) -> list[Daemon]:
    found = []
    for process in processes:
        if len(process.args) > 2 and process.args[-2] == "org.gradle.launcher.daemon.bootstrap.GradleDaemon":
            log = GRADLE_HOME / "daemon" / process.args[-1] / f"daemon-{process.pid}.out.log"
            found.append(Daemon(process, descendants(process, processes), *logs.state(log)))
    return found


class Settings:
    """What a daemon must have been started with for this run to be given it."""

    def __init__(self, arguments: list[str]):
        wrapper = (ROOT / "gradle/wrapper/gradle-wrapper.properties").read_text()
        self.gradle = re.search(r"^distributionUrl=.*/gradle-([\d.]+)-", wrapper, re.MULTILINE)[1]
        self.options = set(shlex.split(self.gradle_property("org.gradle.jvmargs") or ""))
        home = self.gradle_property("org.gradle.java.home") or os.environ.get("JAVA_HOME")
        self.java = os.path.realpath(f"{home}/bin/java" if home else shutil.which("java") or "")
        # Anything that picks a daemon some other way. Then none is counted on.
        given = arguments + shlex.split(os.environ.get("GRADLE_OPTS", ""))
        special = r"--(no-)?daemon$|-D(org\.gradle\.(jvmargs|java\.home|daemon))\b"
        self.is_usual = not any(re.match(special, argument) for argument in given)

    @staticmethod
    def gradle_property(name: str) -> str | None:
        """[name] as Gradle reads it: the user's own gradle.properties go before the project's."""
        for file in (GRADLE_HOME / "gradle.properties", ROOT / "gradle.properties"):
            try:
                found = re.findall(rf"^\s*{re.escape(name)}\s*[=:]\s*(.*?)\s*$", file.read_text(), re.MULTILINE)
            except OSError:
                continue
            if found:
                return found[-1]
        return None

    def fit(self, daemon: Daemon) -> bool:
        args = daemon.process.args
        if not self.is_usual or args[-1] != self.gradle or os.path.realpath(args[0]) != self.java:
            return False
        options = args[1 : args.index("-cp")] if "-cp" in args else []
        # Gradle's own, and the locale's.
        added = ("--add-opens", "--add-exports", "-Duser.")
        return {option for option in options if not option.startswith(added)} == self.options


# --- The shared queue -----------------------------------------------------------------------


def device_of(directory: Path) -> str | None:
    """The device [directory] is on as /proc/locks names it, which on Btrfs is not what stat says."""
    try:
        mounts = [line.split() for line in (PROC / "self/mountinfo").read_text().splitlines()]
    except OSError:
        return None
    holding = [mount for mount in mounts if directory.resolve().is_relative_to(mount[4])]
    if not holding:
        return None
    # Of several mounted on the same place, the last one is seen.
    major, minor = max(enumerate(holding), key=lambda found: (len(found[1][4]), found[0]))[1][2].split(":")
    return f"{int(major):02x}:{int(minor):02x}"


def held_slots() -> list[Path]:
    """The slots held by others.

    Only looks at the kernel's list of locks. Trying the locks themselves would take a free slot from
    another repo's run for a moment.
    """
    directory, own = Path(os.environ["SWELL_TURN_DIR"]), os.environ.get("SWELL_SLOT_LOCK")
    try:
        locks = (PROC / "locks").read_text()
    except OSError:
        return []
    device = device_of(directory)
    listed = re.findall(r"^\d+: FLOCK .*? (\w+:\w+):(\d+) ", locks, re.MULTILINE)
    held = {int(inode) for on, inode in listed if device in (None, on)}
    return [lock for lock in sorted(directory.glob("slot-*.lock")) if str(lock) != own and lock.stat().st_ino in held]


def runs_in_slots(slots: list[Path]) -> dict[Path, tuple[str, Size]]:
    """The runs of Swell and Fetch that hold a slot, by checkout: what the slot says, and their size."""
    found = {}
    for lock in slots:
        note = lock.read_text().strip()
        match = re.fullmatch(r"(.+?) in (/.*) since \d\d:\d\d", note)
        root = native_root(match[2]) if match else None
        if root and lock.name != EMULATOR_LOCK:
            found[root] = (note, LIGHT if match[1].endswith(LIGHT_MARK) else HEAVY)
    return found


# --- Counting -------------------------------------------------------------------------------


@dataclass
class Count:
    """How much of [need] a run would have, and why, in MB."""

    need: int
    have: int
    lines: list[str]

    @property
    def is_enough(self) -> bool:
        return self.have >= self.need

    def __str__(self) -> str:
        return f"{gb(max(self.have, 0))} of {gb(self.need)} GB"


def at_most_a_share(need: int) -> int:
    total = memory_mb("meminfo", "MemTotal")
    return need if total is None else min(need, int(total * MAX_SHARE))


def grows_to(size: Size) -> int:
    """What a build may come to hold: on a smaller machine, less by as much as it waits for less."""
    return at_most_a_share(size.need) * size.run // size.need


def own_size() -> Size:
    return LIGHT if os.environ.get("SWELL_RUN_SIZE") == "light" else HEAVY


def needed() -> int:
    """What this run's build needs."""
    chosen = os.environ.get("SWELL_BUILD_MEMORY_MB")
    if chosen is None:
        return at_most_a_share(own_size().need)
    if not re.fullmatch(r"[0-9]+", chosen):
        raise SystemExit("SWELL_BUILD_MEMORY_MB must be a number of megabytes; 0 turns the check off.")
    return int(chosen)


def count(settings: Settings, need: int, logs: Logs) -> Count:
    """What there is for this run's build, which needs [need]."""
    have = memory_mb("meminfo", "MemAvailable") or 0
    lines = [f"  {gb(have)} GB is available"]
    processes, slots = own_processes(), held_slots()
    running, ahead = daemons(processes, logs), runs_in_slots(slots)

    def set_aside(size: Size, held: int, note: str):
        nonlocal have
        still = max(0, grows_to(size) - held)
        have -= still
        lines.append(f"  - {gb(still)} GB may yet go to {note}")

    busy = [daemon for daemon in running if not daemon.is_idle]
    for daemon in busy:
        if root := daemon.root:
            # One without a slot is not known to be light.
            note, size = ahead.pop(root, (f"a build in {root}", HEAVY))
            set_aside(size, daemon.memory(), note)
    # These have a slot and no daemon yet.
    for note, size in ahead.values():
        set_aside(size, 0, note)
    if any(lock.name == EMULATOR_LOCK for lock in slots):
        held = sum(p.memory for p in processes if Path(p.args[0]).name.startswith("qemu-system-"))
        still = max(0, EMULATOR_MB - held)
        have -= still
        lines.append(f"  - {gb(still)} GB may yet go to the emulator of Fetch's end-to-end run")

    # Gradle does not say which idle daemon it will give out, so this counts on the smallest, and on none
    # unless one is left when those ahead have theirs. A Kotlin daemon may be compiling for another build.
    idle = sorted(
        (d.memory(with_kotlin=not busy), d.process.pid)
        for d in running
        if d.is_idle and d.is_native and settings.fit(d)
    )
    if len(idle) > len(ahead):
        held, pid = idle[0]
        taken = min(grows_to(own_size()), held)
        have += taken
        lines.append(f"  + {gb(taken)} GB is held by Gradle's idle daemon ({pid}), which this run will take over")
    return Count(need, have, lines)


# --- What dev.sh calls ----------------------------------------------------------------------


def say(message: str):
    print(message, flush=True)


def wait(settings: Settings, need: int, command: str, waited: float) -> bool:
    begun = told = time.monotonic()
    parent, logs, is_waiting = os.getppid(), Logs(), False
    while not (now := count(settings, need, logs)).is_enough:
        minutes = (waited + time.monotonic() - begun) / 60
        if minutes * 60 >= LIMIT:
            print(f"Gave up after {minutes:.0f} minutes without enough memory for {command} ({now}):", file=sys.stderr)
            print("\n".join(now.lines), file=sys.stderr)
            print("SWELL_BUILD_MEMORY_MB sets how much a build waits for; 0 turns this off.", file=sys.stderr)
            return False
        if not is_waiting or time.monotonic() - told >= REMIND:
            start = f"Still waiting for memory after {minutes:.0f} minutes" if is_waiting else "Waiting for memory"
            say("\n".join([f"{start}, for at most {LIMIT // 60} minutes. This {command} would have {now}:", *now.lines]))
            is_waiting, told = True, time.monotonic()
        time.sleep(POLL)
        # Its parent is dev.sh, which may be killed.
        if os.getppid() != parent:
            return False
    if is_waiting:
        say(f"There is enough memory now ({now}).")
    return True


def main(arguments: list[str]) -> int:
    step, *rest = arguments
    waited = int(rest.pop(0)) if step == "wait" else 0
    command = rest[0]
    need = needed()
    if need == 0 or memory_mb("meminfo", "MemAvailable") is None:
        return 0
    settings = Settings(rest[1:])
    if step == "wait":
        return 0 if wait(settings, need, command, waited) else 1
    now = count(settings, need, Logs())
    if now.is_enough:
        return 0
    say(f"The memory went to something else meanwhile; giving the slot back. This {command} would have {now}.")
    return NOT_ENOUGH


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except KeyboardInterrupt:
        sys.exit(130)
