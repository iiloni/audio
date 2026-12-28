"""A made-up machine for the scripts' tests: its memory, its processes and the logs of Gradle's daemons."""

import os
from pathlib import Path

JAVA = "/jdk/bin/java"
OPTIONS = ("-XX:+UseParallelGC", "-Xmx3g", "-Dfile.encoding=UTF-8")
GRADLE = "9.9.4"


class FakeMachine:
    def __init__(self, root: Path, available_gb: float, total_gb: float = 32):
        self.root, self.proc, self.gradle_home, self.total_gb = root, root / "proc", root / "gradle", total_gb
        (self.proc / "self").mkdir(parents=True)
        # The locks are real, those of the private directory the tests queue in.
        (self.proc / "locks").symlink_to("/proc/locks")
        (self.proc / "self/mountinfo").symlink_to("/proc/self/mountinfo")
        self.set_available(available_gb)

    def set_available(self, gb: float):
        # At once, as the kernel's file is never half written.
        new = self.proc / "meminfo.new"
        new.write_text(f"MemTotal: {int(self.total_gb * 2**20)} kB\nMemAvailable: {int(gb * 2**20)} kB\n")
        new.replace(self.proc / "meminfo")

    def checkout(self, app: str, name: str) -> Path:
        path = self.root / name
        path.mkdir(parents=True)
        (path / "settings.gradle.kts").write_text(f'rootProject.name = "{app}"\n')
        return path

    def process(self, pid: int, args: list[str], gb: float, parent: int = 1):
        directory = self.proc / str(pid)
        directory.mkdir()
        (directory / "cmdline").write_text("\0".join(args) + "\0")
        (directory / "stat").write_text(f"{pid} (java) S {parent} 0 0")
        (directory / "status").write_text(f"VmRSS:\t99999999 kB\nRssAnon:\t{int(gb * 2**20)} kB\n")

    def gradle(self, pid: int, gb: float, *builds: Path, idle: bool = True, options=OPTIONS):
        """Gradle's daemon, which built in [builds] one after the other."""
        args = [JAVA, "--add-opens=java.base/java.lang=ALL-UNNAMED", *options, "-Duser.country=US", "-cp", "/daemon.jar"]
        self.process(pid, [*args, "org.gradle.launcher.daemon.bootstrap.GradleDaemon", GRADLE], gb)
        log = self.gradle_home / "daemon" / GRADLE / f"daemon-{pid}.out.log"
        log.parent.mkdir(parents=True, exist_ok=True)
        server = "2026-12-28T00:56:26.633-0500 [INFO] [org.gradle.launcher.daemon.server"
        with log.open("a") as file:
            for build in builds:
                file.write(f"{server}.DefaultIncomingConnectionHandler] Received command: Build{{id=1-2, currentDir={build}}}.\n")
                file.write(f"{server}.DaemonRegistryUpdater] Marking the daemon as busy, address: [1 port:1]\n")
            if idle:
                file.write(f"{server}.DaemonRegistryUpdater] Marking the daemon as idle, address: [1 port:1]\n")

    def kotlin(self, pid: int, gb: float, parent: int):
        self.process(pid, [JAVA, "-Xmx2g", "org.jetbrains.kotlin.daemon.KotlinCompileDaemon", "--x"], gb, parent)
