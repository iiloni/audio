"""tools/autoeq-sync makes the AutoEq catalog that the app bundles. AutoEq's files are made up here, as is its repository."""

import importlib.util
import sqlite3
import struct
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.dont_write_bytecode = True

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("autoeq_sync", ROOT / "tools/autoeq-sync/autoeq_sync.py")
sync = importlib.util.module_from_spec(SPEC)
sys.modules["autoeq_sync"] = sync
SPEC.loader.exec_module(sync)

CURVE = b"GraphicEQ: 20 -7.4; 21 -0.3; 19871 -16.1"
COMMIT = "0123456789abcdef0123456789abcdef01234567"


def result(directory: str) -> str:
    return f"results/{directory}/{directory.rsplit('/', 1)[1]} GraphicEQ.txt"


def upstream(**changes: bytes | None) -> dict[str, bytes]:
    """AutoEq's files. A change is for a name below, where None leaves the file out."""
    files = {
        "readme": ("results/README.md", b"# Recommended\n- [HD 600](./oratory1990/over-ear/Sennheiser%20HD%20600)\n"
                   b"- [HD 58](./crinacle/711%20in-ear/Sennheiser%20HD%2058%20(passive%20Mode))\n"),
        "license": ("LICENSE", b"MIT License"),
        "oratory": (result("oratory1990/over-ear/Sennheiser HD 600"), CURVE),
        "crinacle": (result("crinacle/GRAS 43AG-7 over-ear/Sennheiser HD 600"), CURVE.replace(b"-7.4", b"2.0")),
        # The list of recommended results has it in another case.
        "case": (result("crinacle/711 in-ear/Sennheiser HD 58 (Passive mode)"), CURVE),
    }  # fmt: skip
    found = {path: changes.get(name, content) for name, (path, content) in files.items()}
    return {path: content for path, content in found.items() if content is not None}


class ReadTest(unittest.TestCase):
    def assert_refused(self, message: str, files: dict[str, bytes]):
        with self.assertRaisesRegex(sync.SyncError, message):
            sync.read_entries(files)

    def test_recommended_results_come_first_then_names_in_natural_order(self):
        entries = sync.read_entries(upstream())
        self.assertEqual(
            [(e.name, e.source, e.rig, e.type, e.recommended) for e in entries],
            [
                ("Sennheiser HD 58 (Passive mode)", "crinacle", "711", "IN_EAR", True),
                ("Sennheiser HD 600", "oratory1990", None, "OVER_EAR", True),
                ("Sennheiser HD 600", "crinacle", "GRAS 43AG-7", "OVER_EAR", False),
            ],
        )
        self.assertEqual(entries[1].frequencies, (20, 21, 19871))
        self.assertEqual(entries[1].tenths_of_db, (-74, -3, -161))

    def test_invisible_characters_are_left_out_of_a_name(self):
        self.assertEqual(sync.clean("Bose  QuietComfort\u200b "), "Bose QuietComfort")
        self.assertEqual(sync.clean("e\u0301coute"), "\u00e9coute")

    def test_damaged_curves_are_refused_by_name(self):
        for content, message in {
            b"": "no GraphicEQ line",
            b"Preamp: -6 dB": "no GraphicEQ line",
            b"GraphicEQ: 20 -7.4; 21": "not a frequency",
            b"GraphicEQ: 20 -7.4; 21 nan": "not a frequency",
            b"GraphicEQ: 20 -7.4; 21 -7.35": "not a frequency",
            b"GraphicEQ: 20 -7.4": "fewer than two",
            b"GraphicEQ: 21 -7.4; 20 -7.4": "ascend",
            b"GraphicEQ: 20 -7.4; 40000 -7.4": "out of range",
            b"GraphicEQ: 20 -7.4; 21 400.0": "out of range",
            b"GraphicEQ: 20 -7.4; 21 \xff": "UTF-8",
            b"GraphicEQ: 20 -7.4; " + b"x" * 5_000_000: "not a frequency.{0,100}$",
        }.items():
            with self.subTest(content[:40]):
                self.assert_refused(f"oratory1990/over-ear/Sennheiser HD 600/.*{message}", upstream(oratory=content))

    def test_what_does_not_fit_together_is_refused(self):
        self.assert_refused("one set of frequencies", upstream(crinacle=b"GraphicEQ: 20 1.0; 22 1.0; 19871 1.0"))
        self.assert_refused("README.md is missing", upstream(readme=None))
        self.assert_refused("not in the results", upstream(case=None))
        self.assert_refused("exactly one recommended", upstream() | {result("Kazi/in-ear/New"): CURVE})
        self.assert_refused("source, a rig", upstream() | {result("Kazi/on-ear/New"): CURVE})
        self.assert_refused("source, a rig", upstream() | {"results/Kazi GraphicEQ.txt": CURVE})
        self.assert_refused("no results", {"results/README.md": b""})


class SearchTermsTest(unittest.TestCase):
    def test_a_name_is_found_from_each_of_its_parts(self):
        self.assertEqual(
            sync.search_terms("Sony WF-1000XM4"), ["sonywf1000xm4", "wf1000xm4", "1000xm4", "xm4", "4"]
        )
        self.assertEqual(sync.search_terms("QuietComfort"), ["quietcomfort", "comfort"])
        self.assertEqual(sync.search_terms("Caf\u00e9Noir"), ["cafenoir", "noir"])
        self.assertEqual(sync.search_terms("\u00e9coute \u00d8"), ["ecouteo", "o"])
        self.assertEqual(sync.search_terms("+"), [])

    def test_the_app_has_the_same_length_limit(self):
        app = (ROOT / "app/src/main/kotlin/org/iloni/audio/autoeq/SearchTerms.kt").read_text(encoding="utf-8")
        self.assertIn(f"const val MAX_LENGTH = {sync.MAX_TERM}\n", app)
        self.assertEqual(max(map(len, sync.search_terms("Sennheiser " * 10))), sync.MAX_TERM)


class CatalogTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.directory = Path(directory.name)
        self.schema = sync.latest_schema(sync.SCHEMAS)

    def write(self, name: str, files: dict[str, bytes]) -> Path:
        path = self.directory / name
        sync.write_catalog(path, sync.read_entries(files), self.schema, COMMIT, "2025-07-20")
        return path

    def test_the_same_input_gives_the_same_file(self):
        files = upstream()
        first = self.write("first.db", files).read_bytes()
        second = self.write("second.db", dict(reversed(files.items()))).read_bytes()
        self.assertEqual(first, second)
        self.assertEqual(sync.version_of(first), self.schema["version"])

    def test_the_database_has_what_room_and_the_app_look_for(self):
        database = sqlite3.connect(self.write("catalog.db", upstream()))
        self.addCleanup(database.close)
        self.assertEqual(
            database.execute("SELECT identity_hash FROM room_master_table").fetchall(), [(self.schema["identityHash"],)]
        )
        self.assertEqual(
            database.execute("SELECT rowid FROM search WHERE search MATCH 'hd600* gras*'").fetchall(), [(3,)]
        )
        gains = database.execute("SELECT gainsTenthsDb FROM curves WHERE entryId = 2").fetchone()[0]
        self.assertEqual(struct.unpack("<3h", gains), (-74, -3, -161))
        self.assertEqual(
            database.execute("SELECT upstreamCommit, upstreamDate, frequenciesHz FROM snapshot").fetchall(),
            [(COMMIT, "2025-07-20", struct.pack("<3h", 20, 21, 19871))],
        )

    def test_the_newest_schema_is_the_one_with_the_highest_number(self):
        for version in (2, 10, 9):
            (self.directory / f"{version}.json").write_text(f'{{"database": {{"version": {version}}}}}')
        self.assertEqual(sync.latest_schema(self.directory)["version"], 10)
        with self.assertRaisesRegex(sync.SyncError, "build the app first"):
            sync.latest_schema(self.directory / "none")

    def test_a_changed_catalog_needs_a_higher_version(self):
        target = self.directory / "assets" / "catalog.db"
        old = self.write("old.db", upstream()).read_bytes()
        new = self.write("new.db", upstream(crinacle=None)).read_bytes()
        self.assertTrue(sync.install(old, target, replace=False))
        self.assertFalse(sync.install(old, target, replace=False))
        with self.assertRaisesRegex(sync.SyncError, "VERSION"):
            sync.install(new, target, replace=False)
        self.assertEqual(target.read_bytes(), old)
        self.assertTrue(sync.install(new, target, replace=True))
        self.schema["version"] += 1
        self.assertTrue(sync.install(self.write("newer.db", upstream()).read_bytes(), target, replace=False))


class FetchTest(unittest.TestCase):
    def test_only_what_is_needed_is_read_from_the_pinned_commit(self):
        with tempfile.TemporaryDirectory() as directory:
            origin = Path(directory) / "origin"

            def git(*args: str) -> str:
                identity = ("-c", "user.name=Test", "-c", "user.email=test@example.com", "-c", "commit.gpgsign=false")
                return subprocess.run(
                    ["git", "-C", str(origin), *identity, *args], stdout=subprocess.PIPE, check=True, text=True
                ).stdout.strip()

            origin.mkdir()
            git("init", "--quiet")
            git("config", "uploadpack.allowFilter", "true")
            git("config", "uploadpack.allowAnySHA1InWant", "true")
            for path, content in (upstream() | {"autoeq/code.py": b"raise SystemExit"}).items():
                (origin / path).parent.mkdir(parents=True, exist_ok=True)
                (origin / path).write_bytes(content)
            git("add", ".")
            git("commit", "--quiet", "--message=pinned", "--date=2025-07-20T12:00:00Z")
            commit = git("rev-parse", "HEAD")
            git("rm", "-r", "--quiet", "results")
            git("commit", "--quiet", "--message=later")

            repo = Path(directory) / "cache"
            for _ in range(2):
                files, date = sync.fetch(repo, commit, origin.as_uri())
                self.assertEqual(files, upstream())
                self.assertRegex(date, r"^\d{4}-\d\d-\d\d$")


class BundledTest(unittest.TestCase):
    """What is committed belongs together."""

    def test_the_catalog_is_from_the_pinned_commit_and_the_newest_schema(self):
        catalog = sync.ASSETS / "catalog.db"
        schema = sync.latest_schema(sync.SCHEMAS)
        self.assertEqual(sync.version_of(catalog.read_bytes()), schema["version"])
        database = sqlite3.connect(f"{catalog.as_uri()}?mode=ro&immutable=1", uri=True)
        self.addCleanup(database.close)
        self.assertEqual(
            database.execute("SELECT upstreamCommit, identity_hash FROM snapshot, room_master_table").fetchall(),
            [(sync.COMMIT, schema["identityHash"])],
        )

    def test_the_license_is_in_the_app_and_in_the_repository(self):
        license_text = (sync.ASSETS / "LICENSE").read_text(encoding="utf-8")
        self.assertIn("Jaakko Pasanen", license_text)
        self.assertIn(license_text.strip(), (ROOT / "THIRD_PARTY_LICENSES").read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
