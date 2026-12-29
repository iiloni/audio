"""scripts/release.py: versions, release notes, the wait for CI and the checks of the APK."""

import importlib.util
import io
import json
import os
import subprocess
import tempfile
import unittest
import zipfile
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "release.py"
spec = importlib.util.spec_from_file_location("release", SCRIPT)
release = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release)

SHA = "7c1c1663c0645f2685fa9ac8793963414494435f"
CERT = "5a3a2207543003f9cb4e91fa0ff899f7420ba106e3a08fbe5f6feff9f5cd9b12"
VERSION, CODE = "0.1.0", 1_300_000_007

# What the tools printed for a stableRelease that was signed with a throwaway key.
BADGING = f"""package: name='org.iloni.swell' versionCode='{CODE}' versionName='{VERSION}' platformBuildVersionName='17'
minSdkVersion:'34'
application-label:'Audio'
application: label='Audio' icon='res/E4.xml'
"""
SIGNATURE = f"""Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): false
Verified using v3.1 scheme (APK Signature Scheme v3.1): false
Verified using v4 scheme (APK Signature Scheme v4): false
Verified for SourceStamp: false
Number of signers: 1
Signer #1 certificate DN: CN=Throwaway test
Signer #1 certificate SHA-256 digest: {CERT}
Signer #1 certificate SHA-1 digest: c823fcd9159bcfed92f19b28891dfd56edbff2a8
"""
R8 = b'\x00~~R8{"backend":"dex","compilation-mode":"release","min-api":34,"r8-mode":"full","version":"9.5.29"}\x00'
D8 = b'\x00~~D8{"backend":"dex","compilation-mode":"debug","min-api":34,"version":"9.5.29"}\x00'
METADATA = {
    "applicationId": "org.iloni.swell",
    "variantName": "stableRelease",
    "elements": [
        {"type": "SINGLE", "filters": [], "versionCode": CODE, "versionName": VERSION, "outputFile": "app-stable-release.apk"}
    ],
}


class Scratch(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)

    def refuses(self, message=""):
        return self.assertRaisesRegex(release.ReleaseError, message)


class VersionTest(Scratch):
    def test_only_plain_versions_are_release_tags(self):
        self.assertEqual(release.parse_tag("v1.20.3"), (1, 20, 3))
        for tag in ("1.0.0", "v1.0", "v01.0.0", "v1.0.0-preview", "v1.0.0+1", " v1.0.0", "v1.0.0\n", "v1.0.٣", "v" + "1" * 70 + ".0.0", None):
            with self.subTest(tag), self.refuses("not a release tag"):
                release.parse_tag(tag)

    def test_the_next_version_follows_the_highest(self):
        tags = ["v0.9.0", "v0.10.1", "nightly", "v0.10.0", "v2.0.0-preview"]
        for bump, expected in (("patch", "v0.10.2"), ("minor", "v0.11.0"), ("major", "v1.0.0")):
            self.assertEqual(release.next_tag(tags, bump), expected)
        self.assertEqual(release.next_tag([], "minor"), "v0.1.0")
        with self.refuses():
            release.next_tag(tags, "promote")

    def test_a_release_must_be_newer_than_all_published_ones(self):
        def listed(tag, draft=False):
            return {"tag_name": tag, "draft": draft}

        releases = [listed("v0.2.0"), listed("v0.10.0"), listed("v0.12.0", draft=True), listed("other")]
        codes = {"v0.10.0": CODE}

        def check(tag, code, among=releases):
            return release.require_newest(tag, code, among, lambda newest: codes[newest["tag_name"]])

        self.assertIs(check("v0.11.0", CODE + 1), False)
        self.assertIs(check("v0.12.0", CODE + 1), True)
        self.assertIs(check("v0.1.0", 1, []), False)
        for published in ("v0.10.0", "v0.2.0"):
            with self.refuses("already published, and is never overwritten"):
                check(published, CODE + 1)
        with self.refuses("v0.10.0 is already published, and Android"):
            check("v0.9.0", CODE + 1)
        # A run from before the last release that is run again.
        for code in (CODE, CODE - 1):
            with self.refuses("start Release anew on v0.11.0"):
                check("v0.11.0", code)

    def test_version_codes_stay_in_swells_range(self):
        self.assertEqual(release.version_code("1"), 1_300_000_001)
        self.assertEqual(release.version_code("99999999"), 1_399_999_999)
        for run in ("0", "-1", "01", "1e3", "100000000", "", None):
            with self.subTest(run), self.refuses():
                release.version_code(run)

    def test_gradle_has_the_same_range(self):
        build = (SCRIPT.parents[1] / "app" / "build.gradle.kts").read_text(encoding="utf-8")
        first, last = release.VERSION_CODE_BASE + 1, release.VERSION_CODE_BASE + release.MAX_RUN_NUMBER
        self.assertIn(f"val versionCodes = {first:_}..{last:_}\n", build)


class HistoryTest(Scratch):
    def setUp(self):
        super().setUp()
        person = {f"GIT_{role}_{key}": value for role in ("AUTHOR", "COMMITTER") for key, value in (("NAME", "T"), ("EMAIL", "t@example.com"))}
        # Neither the user's configuration nor, in a Git hook, the repository this runs for.
        kept = {key: value for key, value in os.environ.items() if not key.startswith("GIT")}
        patcher = mock.patch.dict(os.environ, {**kept, **person, "GIT_CONFIG_GLOBAL": os.devnull, "GIT_CONFIG_NOSYSTEM": "1"}, clear=True)
        patcher.start()
        self.addCleanup(patcher.stop)
        self.git("init", "--quiet", "--initial-branch=main")

    def git(self, *args):
        return release.git(self.root, *args)

    def commit(self, *message, tag=None):
        self.git("commit", "--quiet", "--allow-empty", *(part for text in message for part in ("-m", text)))
        if tag:
            self.git("tag", "-a", "-m", tag, tag)

    def notes(self, tag=None):
        return release.changelog(self.root, "o/r", tag)

    def test_the_next_tag_goes_by_what_head_contains_and_creates_nothing(self):
        self.commit("feat: one")
        self.assertEqual(release.next_tag_for_head(self.root, "minor"), "v0.1.0")
        self.assertEqual(self.git("tag"), "")
        self.commit("feat: two", tag="v0.1.0")
        self.commit("feat: three")
        self.assertEqual(release.next_tag_for_head(self.root, "patch"), "v0.1.1")

    def test_a_tag_on_a_later_commit_is_not_reused(self):
        self.commit("feat: one", tag="v0.1.0")
        self.commit("feat: two", tag="v0.2.0")
        self.git("checkout", "--quiet", "v0.1.0")
        # Nor does a lower version follow a higher one.
        for bump in ("minor", "patch"):
            with self.subTest(bump), self.refuses("v0.2.0 is on a commit"):
                release.next_tag_for_head(self.root, bump)

    def test_a_commit_is_released_once(self):
        self.commit("feat: one", tag="v0.1.0")
        with self.refuses("is v0.1.0 already"):
            release.next_tag_for_head(self.root, "patch")

    def test_the_notes_list_the_changes_since_the_last_release(self):
        self.commit("feat: old", tag="v0.1.0")
        self.commit("fix(dsp): no clicks (#3)")
        self.commit("feat(ui): show the curve (AUD-7) (#2)")
        self.commit("docs: explain <things> (AUD-8, AUD-9)")
        self.commit("feat!: drop a format", "BREAKING CHANGE: export again")
        self.commit("Not conventional", tag="v0.2.0")
        self.commit("feat: later")
        notes = self.notes("v0.2.0")
        self.assertTrue(notes.startswith("Changes since [0.1.0](https://github.com/o/r/releases/tag/v0.1.0).\n"))
        places = [notes.index(text) for text in ("### Breaking changes", "### Features", "### Fixes", "Other changes (2)")]
        self.assertEqual(places, sorted(places))
        self.assertIn("- **ui:** show the curve ([#2](https://github.com/o/r/pull/2))\n", notes)
        self.assertIn("- docs: explain &lt;things> ([", notes)
        self.assertIn("- drop a format ([", notes)
        self.assertNotIn("old", notes)
        self.assertNotIn("later", notes)
        self.assertTrue(notes.endswith("**Full changelog:** https://github.com/o/r/compare/v0.1.0...v0.2.0\n"))
        unreleased = self.notes()
        self.assertTrue(unreleased.startswith("Unreleased changes since [0.2.0]"))
        self.assertIn("- later", unreleased)

    def test_the_first_release_lists_everything(self):
        self.commit("feat: one", tag="v0.1.0")
        notes = self.notes("v0.1.0")
        self.assertTrue(notes.startswith("First release.\n"))
        self.assertIn("- one", notes)
        with self.refuses("no tag v0.3.0"):
            self.notes("v0.3.0")

    def test_a_shallow_clone_is_refused(self):
        self.commit("feat: one")
        self.commit("feat: two")
        clone = self.root / "clone"
        self.git("clone", "--quiet", "--depth=1", self.root.as_uri(), str(clone))
        with self.refuses("full history"):
            release.changelog(clone, "o/r", None)
        with self.refuses("full history"):
            release.next_tag_for_head(clone, "minor")

    def test_commit_text_is_neither_markup_nor_a_mention(self):
        self.assertEqual(release.inline("a <b> [c](d) `<e>`"), "a &lt;b> \\[c\\](d) `<e>`")
        self.assertEqual(release.inline("call __init__ *once* &lt; `a_b`"), r"call \_\_init\_\_ \*once\* &amp;lt; `a_b`")
        self.assertEqual(release.inline("hoist @Composable, thank @a/b, `@Keep`"), "hoist `@Composable`, thank `@a/b`, `@Keep`")
        self.assertEqual(release.inline("mail a@b.com"), "mail a@b.com")


def run(id, conclusion="success", **other):
    status = "completed" if conclusion else "in_progress"
    usual = {"head_sha": SHA, "head_branch": "main", "path": ".github/workflows/ci.yml", "event": "push"}
    return {"id": id, "status": status, "conclusion": conclusion, "html_url": f"https://ci/{id}", **usual, **other}


class WaitForCiTest(Scratch):
    def wait(self, *answers, jobs=("check", "validation"), conclusion="success"):
        """Each answer is what GitHub lists at one look, the last one from then on."""
        self.time, answers = 0, list(answers)

        def runs():
            answer = answers.pop(0) if len(answers) > 1 else answers[0]
            if isinstance(answer, Exception):
                raise answer
            return answer

        def sleep(seconds):
            self.time += seconds

        listed = [{"name": name, "status": "completed", "conclusion": conclusion} for name in jobs]
        return release.wait_for_ci(SHA, runs, lambda _: listed, now=lambda: self.time, sleep=sleep)

    def test_a_pass_on_main_counts_at_once(self):
        self.assertEqual(self.wait([run(5)]), "https://ci/5")
        self.assertEqual(self.time, 0)
        self.assertEqual(self.wait([run(6, "failure"), run(5, event="workflow_dispatch")]), "https://ci/5")

    def test_a_run_elsewhere_does_not(self):
        for other in ({"event": "pull_request"}, {"head_branch": "feat/x"}, {"head_sha": "a" * 40}, {"path": ".github/workflows/x.yml"}):
            with self.subTest(other), self.refuses("CI has no run"):
                self.wait([run(5, **other)])

    def test_it_waits_for_a_run_to_appear_and_to_end(self):
        self.assertEqual(self.wait([], [], [run(5, None)], [run(5, None)], [run(5)]), "https://ci/5")

    def test_a_run_that_did_not_pass_ends_the_release(self):
        for conclusion in ("failure", "cancelled", "skipped", "timed_out"):
            with self.subTest(conclusion), self.refuses("CI has not passed .*https://ci/5"):
                self.wait([run(5, conclusion)])
        # Run again, it is waited for.
        self.assertEqual(self.wait([run(5, None, run_attempt=2)], [run(5)]), "https://ci/5")

    def test_both_jobs_must_have_passed(self):
        for jobs in ((), ("check",), ("validation",), ("check", "checks before approval")):
            with self.subTest(jobs), self.refuses("has not passed"):
                self.wait([run(5)], jobs=jobs)
        with self.refuses("has not passed"):
            self.wait([run(5)], conclusion="skipped")

    def test_the_jobs_are_those_of_ci(self):
        ci = (SCRIPT.parents[1] / ".github" / "workflows" / release.CI_WORKFLOW).read_text(encoding="utf-8")
        self.assertIn("\n  check:\n", ci)
        self.assertIn("|| 'validation' }}\n", ci)

    def test_it_gives_up_in_time(self):
        with self.refuses("Timed out"):
            self.wait([run(5, None)])
        self.assertGreaterEqual(self.time, 45 * 60)

    def test_a_bad_answer_is_asked_again_but_not_for_ever(self):
        error = subprocess.CalledProcessError(1, "gh")
        self.assertEqual(self.wait(error, error, error, error, [run(5)]), "https://ci/5")
        with self.refuses("does not answer"):
            self.wait(error)


class RequireTagTest(Scratch):
    def check(self, *answers):
        environment = {"GITHUB_REPOSITORY": "o/r", "GITHUB_SHA": SHA, "RELEASE_TAG": "v0.1.0"}
        objects = [{"object": {"type": kind, "sha": sha}} for kind, sha in answers]
        with mock.patch.dict(os.environ, environment), mock.patch.object(release, "gh_api", side_effect=objects):
            release.require_tag_command()

    def test_the_tag_must_still_name_the_built_commit(self):
        self.check(("commit", SHA))
        self.check(("tag", "b" * 40), ("commit", SHA))
        for answers in ([("commit", "b" * 40)], [("tag", SHA), ("commit", "b" * 40)], [("tree", SHA)]):
            with self.subTest(answers), self.refuses("no longer names"):
                self.check(*answers)


class ApkTest(Scratch):
    def setUp(self):
        super().setUp()
        self.built, self.tools, self.out = self.root / "apk", self.root / "tools", self.root / "out"
        self.built.mkdir()
        self.tools.mkdir()

    def package(self, badging=BADGING, signature=SIGNATURE, dex=(R8,), metadata=METADATA, version=VERSION, code=CODE, cert=CERT, commit=SHA):
        (self.built / "output-metadata.json").write_text(json.dumps(metadata), encoding="utf-8")
        with zipfile.ZipFile(self.built / "app-stable-release.apk", "w") as apk:
            for number, content in enumerate(dex, 1):
                apk.writestr(f"classes{number if number > 1 else ''}.dex", content)
        for tool, text in {"aapt2": badging, "apksigner": signature}.items():
            (self.tools / tool).write_text(f"#!/bin/sh\ncat <<'EOF'\n{text}EOF\n", encoding="utf-8")
            (self.tools / tool).chmod(0o755)
        options = {"version": version, "version-code": code, "apk-dir": self.built, "out": self.out, "build-tools": self.tools, "cert-sha256": cert}
        with mock.patch.dict(os.environ, {"GITHUB_SHA": commit}), redirect_stdout(io.StringIO()):
            release.main(["package", *(str(part) for name, value in options.items() for part in (f"--{name}", value))])

    def test_the_assets_are_the_contract_with_the_updater(self):
        self.package()
        apk = self.out / "swell-0.1.0.apk"
        self.assertEqual(sorted(path.name for path in self.out.iterdir()), ["swell-0.1.0.apk", "swell-0.1.0.apk.sha256", "swell-release.json"])
        digest = release.sha256_file(apk)
        self.assertEqual((self.out / "swell-0.1.0.apk.sha256").read_text(encoding="utf-8"), f"{digest}  swell-0.1.0.apk\n")
        self.assertEqual(
            json.loads((self.out / "swell-release.json").read_text(encoding="utf-8")),
            {
                "schemaVersion": 1,
                "tag": "v0.1.0",
                "version": "0.1.0",
                "channel": "stable",
                "applicationId": "org.iloni.swell",
                "versionCode": 1_300_000_007,
                "commit": SHA,
                "signingCertSha256": CERT,
                "apks": [{"abi": "universal", "name": "swell-0.1.0.apk", "sha256": digest, "size": apk.stat().st_size}],
            },
        )

    def test_any_other_apk_is_refused_and_leaves_nothing_to_publish(self):
        element = METADATA["elements"][0]
        cases = {
            "not org.iloni.swell": {"badging": BADGING.replace("swell'", "swell.dev'")},
            r"is version 0\.1\.0 \(1300000008\)": {"badging": BADGING.replace("007'", "008'")},
            r"is version 0\.1\.1 ": {"badging": BADGING.replace("Name='0.1.0'", "Name='0.1.1'")},
            "no package": {"badging": ""},
            "is debuggable": {"badging": BADGING + "application-debuggable\n"},
            "tests only": {"badging": BADGING + "testOnly='-1'\n"},
            "not verify": {"signature": "DOES NOT VERIFY\n" + SIGNATURE},
            "no signature of scheme": {"signature": SIGNATURE.replace("v2): true", "v2): false")},
            "one signer": {"signature": SIGNATURE.replace("signers: 1", "signers: 2")},
            "one signer.": {"signature": SIGNATURE + f"Signer #2 certificate SHA-256 digest: {CERT}\n"},
            "debug key": {"signature": SIGNATURE.replace("CN=Throwaway test", "C=US, O=Android, CN=Android Debug")},
            "not signed with the release key": {"cert": "a" * 64},
            "not optimized the APK's classes.dex": {"dex": (D8,)},
            "not optimized the APK's classes.dex.": {"dex": (b"nothing",)},
            "not optimized .*classes2": {"dex": (R8, R8 + D8)},
            "not optimized the APK's classes": {"dex": (R8.replace(b'"release"', b'"debug"'),)},
            "not optimized the APK": {"dex": (R8.replace(b'"full"', b'"compatibility"'),)},
            "no code": {"dex": ()},
            "built stableDebug": {"metadata": {**METADATA, "variantName": "stableDebug"}},
            r"of org\.iloni\.swell\.dev": {"metadata": {**METADATA, "applicationId": "org.iloni.swell.dev"}},
            "several APKs": {"metadata": {**METADATA, "elements": [element, element]}},
            "several APKs,": {"metadata": {**METADATA, "elements": [{**element, "filters": [{"filterType": "ABI"}]}]}},
            "did not build version": {"code": CODE + 1},
            "not one of Audio's": {"code": 1_400_000_000},
            "not a release tag": {"version": "0.1.0-dev"},
            "GITHUB_SHA": {"commit": "abc"},
        }
        for message, change in cases.items():
            with self.subTest(message), self.refuses(message):
                self.package(**change)
            self.assertFalse(self.out.exists())

    def test_the_certificate_is_read_from_keytool(self):
        colons = ":".join(CERT[i : i + 2] for i in range(0, 64, 2)).upper()
        listing = f"Alias name: x\nCertificate fingerprints:\n\t SHA1: C8:23\n\t SHA256: {colons}\nSignature algorithm name: SHA384withRSA\n"
        self.assertEqual(release.parse_keytool_sha256(listing), CERT)
        for text in ("", "keytool error: alias <x> does not exist\n", listing * 2):
            with self.subTest(text[:20]), self.refuses("alias and password"):
                release.parse_keytool_sha256(text)


class CommandLineTest(Scratch):
    def call(self, *args, **env):
        environment = {"PATH": os.environ["PATH"], "GITHUB_OUTPUT": str(self.root / "output"), **env}
        return subprocess.run(["python3", "-I", str(SCRIPT), *args], env=environment, cwd=self.root, capture_output=True, text=True, timeout=30)

    def test_metadata_sets_the_outputs(self):
        done = self.call("metadata", GITHUB_REF_NAME="v1.2.3", GITHUB_RUN_NUMBER="3")
        self.assertEqual((done.returncode, done.stderr), (0, ""))
        self.assertEqual((self.root / "output").read_text(encoding="utf-8"), "version=1.2.3\nversion_code=1300000003\n")
        self.assertEqual(self.call("metadata", GITHUB_REF_NAME="main", GITHUB_RUN_NUMBER="3").returncode, 1)

    def test_require_newest_reads_githubs_releases(self):
        described = {"tag_name": "v0.1.0", "draft": False, "assets": [{"name": "x.apk", "id": 1}, {"name": "swell-release.json", "id": 2}]}
        answers = {"repos/o/r/releases?per_page=100": [[described], []], "repos/o/r/releases/assets/2": {"versionCode": CODE}}
        environment = {"GITHUB_REPOSITORY": "o/r", "RELEASE_TAG": "v0.2.0", "GITHUB_OUTPUT": ""}

        def call(code):
            with mock.patch.dict(os.environ, {**environment, "SWELL_VERSION_CODE": str(code)}), redirect_stdout(io.StringIO()) as printed:
                with mock.patch.object(release, "gh_api", side_effect=lambda *args: answers[args[-1]]):
                    release.main(["require-newest"])
            return printed.getvalue()

        self.assertEqual(call(CODE + 1), "draft=false\n")
        with self.refuses("not above"):
            call(CODE)
        described["assets"].pop()
        with self.refuses("has no swell-release.json"):
            call(CODE + 1)

    def test_a_failure_is_one_message(self):
        for args in (("require-newest",), ("wait-for-ci",), ("changelog",)):
            done = self.call(*args)
            with self.subTest(args):
                self.assertEqual(done.returncode, 1)
                self.assertTrue(done.stderr.strip())
                self.assertNotIn("Traceback", done.stderr)


if __name__ == "__main__":
    unittest.main()
