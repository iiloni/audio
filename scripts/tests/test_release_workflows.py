"""The workflows: what holds for all of them, and the safeguards of the two that release. Nothing else runs
those before a release does, so their scripts that decide something are run here."""

import os
import re
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WORKFLOWS = ROOT / ".github" / "workflows"
SECRETS = {"ANDROID_KEYSTORE_BASE64", "ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_ALIAS", "ANDROID_KEY_PASSWORD"}
RELEASING = ("tag-release.yml", "release.yml")

try:
    import yaml
except ImportError:  # pragma: no cover - depends on the host
    yaml = None
    if os.environ.get("GITHUB_ACTIONS") == "true":
        raise


def load(name):
    workflow = yaml.safe_load((WORKFLOWS / name).read_text(encoding="utf-8"))
    # YAML 1.1 reads the key `on` as true.
    workflow["on"] = workflow.pop(True)
    return workflow


def steps(workflow):
    return [(name, step) for name, job in workflow["jobs"].items() for step in job["steps"]]


def named(job, name):
    return next(step for step in job["steps"] if step.get("name") == name)


def bash(script, **env):
    with tempfile.TemporaryDirectory() as folder:
        environment = {"PATH": os.environ["PATH"], "RUNNER_TEMP": folder, "GITHUB_STEP_SUMMARY": f"{folder}/summary", **env}
        # As GitHub runs a step with `shell: bash`.
        command = ["bash", "--noprofile", "--norc", "-eo", "pipefail", "-c", script]
        return subprocess.run(command, env=environment, cwd=folder, capture_output=True, text=True, timeout=30)


@unittest.skipIf(yaml is None, "PyYAML is not installed; CI runs these.")
class AllWorkflowsTest(unittest.TestCase):
    def setUp(self):
        self.workflows = {path.name: load(path.name) for path in sorted(WORKFLOWS.glob("*.yml"))}

    def test_every_action_is_pinned_to_a_commit_and_the_same_one_everywhere(self):
        pins = {}
        for name, workflow in self.workflows.items():
            for job, step in steps(workflow):
                if "uses" in step:
                    with self.subTest(workflow=name, job=job, uses=step["uses"]):
                        self.assertRegex(step["uses"], r"^[\w.-]+/[\w./-]+@[0-9a-f]{40}$")
                        action, commit = step["uses"].split("@")
                        self.assertEqual(pins.setdefault(action, commit), commit)

    def test_a_job_may_only_read_unless_it_says_otherwise(self):
        for name, workflow in self.workflows.items():
            with self.subTest(name):
                self.assertEqual(workflow["permissions"], {"contents": "read"})

    def test_no_script_contains_an_expression(self):
        for name, workflow in self.workflows.items():
            for job, step in steps(workflow):
                with self.subTest(workflow=name, job=job, step=step.get("name")):
                    self.assertNotIn("${{", step.get("run", ""))
                    self.assertNotIn("${{", step.get("with", {}).get("script", ""))

    def test_no_checkout_keeps_its_credentials(self):
        for name, workflow in self.workflows.items():
            for job, step in steps(workflow):
                if step.get("uses", "").startswith("actions/checkout@"):
                    with self.subTest(workflow=name, job=job):
                        self.assertIs(step["with"]["persist-credentials"], False)

    def test_all_builds_use_the_same_sdk(self):
        installed = []
        for name, job in (("ci.yml", "check"), ("release.yml", "android")):
            job = self.workflows[name]["jobs"][job]
            run = named(job, "Install Android SDK packages")["run"]
            installed.append(run.replace("$BUILD_TOOLS_VERSION", job.get("env", {}).get("BUILD_TOOLS_VERSION", "")))
        self.assertEqual(*installed)


@unittest.skipIf(yaml is None, "PyYAML is not installed; CI runs these.")
class ReleasingTest(unittest.TestCase):
    """What Tag release and Release have in common."""

    def setUp(self):
        self.first = {name: next(iter(load(name)["jobs"].values()))["steps"] for name in RELEASING}

    def test_first_of_all_releases_must_be_on(self):
        for name, steps_ in self.first.items():
            with self.subTest(name):
                self.assertEqual(steps_[0]["env"], {"ENABLED": "${{ vars.RELEASES_ENABLED }}"})
                self.assertEqual(bash(steps_[0]["run"], ENABLED="true").returncode, 0)
                for value in ("", "TRUE", "false", "1", " true"):
                    done = bash(steps_[0]["run"], ENABLED=value)
                    self.assertEqual(done.returncode, 1)
                    self.assertIn("::error::Releases are off.", done.stdout)

    def test_then_the_secrets_must_be_set_and_none_reaches_the_runner(self):
        for name, steps_ in self.first.items():
            with self.subTest(name):
                self.assertEqual(steps_[1]["env"], {secret: f"${{{{ secrets.{secret} != '' }}}}" for secret in SECRETS})
                complete = dict.fromkeys(SECRETS, "true")
                self.assertEqual(bash(steps_[1]["run"], **complete).returncode, 0)
                for secret in SECRETS:
                    done = bash(steps_[1]["run"], **{**complete, secret: "false"})
                    self.assertEqual(done.returncode, 1)
                    self.assertIn(f"::error::Missing Actions secrets: {secret}. ", done.stdout)

    def test_no_run_cancels_another(self):
        groups = {name: load(name)["concurrency"] for name in RELEASING}
        for group in groups.values():
            self.assertEqual((group["queue"], group["cancel-in-progress"]), ("max", False))
        self.assertEqual(len({group["group"] for group in groups.values()}), 2)

    def test_the_wait_for_ci_fits_in_its_job(self):
        for name, job in (("tag-release.yml", "prepare"), ("release.yml", "checks")):
            job = load(name)["jobs"][job]
            with self.subTest(name):
                self.assertTrue(named(job, "Wait for CI")["run"].endswith("release.py wait-for-ci"))
                # Which is an hour, by scripts/release.py.
                self.assertGreater(job["timeout-minutes"], 60)
                self.assertEqual(job["permissions"], {"contents": "read", "actions": "read"})


@unittest.skipIf(yaml is None, "PyYAML is not installed; CI runs these.")
class TagReleaseTest(unittest.TestCase):
    def setUp(self):
        self.workflow = load("tag-release.yml")
        self.prepare, self.tag = self.workflow["jobs"]["prepare"], self.workflow["jobs"]["tag"]

    def test_it_runs_by_hand_and_only_on_main(self):
        self.assertEqual(set(self.workflow["on"]), {"workflow_dispatch"})
        gate = named(self.prepare, "Require the default branch")
        self.assertEqual(gate["env"]["REF"], "${{ github.ref }}")
        self.assertEqual(bash(gate["run"], REF="refs/heads/main", DEFAULT_BRANCH="main").returncode, 0)
        for ref in ("refs/heads/feat/x", "refs/tags/main", "refs/heads/main2"):
            self.assertEqual(bash(gate["run"], REF=ref, DEFAULT_BRANCH="main").returncode, 1)

    def test_the_commit_is_checked_before_there_is_a_tag(self):
        names = [step.get("name") for step in self.prepare["steps"]]
        self.assertLess(names.index("Require the default branch"), names.index("Wait for CI"))
        self.assertLess(names.index("Wait for CI"), names.index("Determine the next version"))
        self.assertEqual(self.tag["needs"], "prepare")

    def test_the_job_that_writes_runs_no_code_of_the_repository(self):
        self.assertEqual(self.tag["permissions"], {"contents": "write", "actions": "write"})
        for step in self.tag["steps"]:
            self.assertTrue(step["uses"].startswith("actions/github-script@"))

    def test_the_tag_is_created_on_the_checked_commit_and_never_moved(self):
        script = self.tag["steps"][0]["with"]["script"]
        self.assertIn("object: context.sha,", script)
        self.assertIn("git.createRef(", script)
        self.assertNotIn("updateRef", script)
        self.assertNotIn("force", script)


@unittest.skipIf(yaml is None, "PyYAML is not installed; CI runs these.")
class ReleaseTest(unittest.TestCase):
    def setUp(self):
        self.workflow = load("release.yml")
        self.jobs = self.workflow["jobs"]

    def test_each_job_waits_for_the_ones_before(self):
        self.assertEqual(self.workflow["on"], {"push": {"tags": ["v*"]}, "workflow_dispatch": None})
        needs = {name: job.get("needs") for name, job in self.jobs.items()}
        self.assertEqual(needs, {"version": None, "checks": "version", "android": ["version", "checks"], "publish": ["version", "android"]})
        # A condition could let one run although an earlier one failed.
        self.assertFalse([name for name, job in self.jobs.items() if "if" in job])

    def test_only_a_tag_on_main_goes_on(self):
        version = self.jobs["version"]
        tag = named(version, "Require a tag")
        self.assertEqual(tag["env"], {"REF_TYPE": "${{ github.ref_type }}"})
        self.assertEqual([bash(tag["run"], REF_TYPE=kind).returncode for kind in ("tag", "branch", "")], [0, 1, 1])

    def test_only_a_commit_of_main_goes_on(self):
        script = named(self.jobs["version"], "Require a commit of the default branch")["run"]
        identity = "-c user.name=t -c user.email=t@example.com -c commit.gpgSign=false"
        commit = f"git {identity} commit --quiet --allow-empty -m"
        # Off main after the clone, as main moves on while releases wait.
        setup = f"""
            git init --quiet --initial-branch=main origin
            (cd origin; {commit} one; git checkout --quiet -b feat/x; {commit} two)
            git clone --quiet origin clone
            (cd origin; git checkout --quiet main; {commit} three)
            cd clone
        """
        git = {"GIT_CONFIG_GLOBAL": os.devnull, "GIT_CONFIG_NOSYSTEM": "1", "DEFAULT_BRANCH": "main"}
        for commit_, code in (("main", 0), ("main~1", 0), ("feat/x", 1)):
            with self.subTest(commit_):
                done = bash(f"{setup}\nGITHUB_SHA=$(git -C ../origin rev-parse {commit_})\n{script}", **git)
                self.assertEqual((done.returncode, "::error::" in done.stdout), (code, code == 1), done.stderr)

    def test_only_publishing_can_write(self):
        for name, permissions in (("version", None), ("android", None), ("publish", {"contents": "write"})):
            self.assertEqual(self.jobs[name].get("permissions"), permissions)

    def test_the_key_is_there_only_for_the_steps_that_need_it(self):
        android = self.jobs["android"]["steps"]
        uses = [index for index, step in enumerate(android) if "secrets.ANDROID_" in str(step.get("env"))]
        first, last = uses[0], uses[-1]
        self.assertEqual(android[first]["name"], "Write the signing key to a temporary file")
        # No action, which is others' code, runs while it is there.
        self.assertFalse([step for step in android[first : last + 2] if "uses" in step])
        removal = android[last + 1]
        self.assertEqual((removal["if"], removal["run"]), ("always()", 'rm -f "$RUNNER_TEMP/release.keystore"'))
        for step in android[first : last + 1]:
            self.assertEqual(step["env"]["ANDROID_KEYSTORE_PATH"], "${{ runner.temp }}/release.keystore")
        for name, step in steps(self.workflow):
            if name != "android" and step.get("name") != "Require the signing secrets":
                self.assertNotIn("secrets.", str(step))
        self.assertNotIn("secrets.", str([job.get("env") for job in self.jobs.values()]))

    def test_the_key_file_is_private_and_whole(self):
        step = named(self.jobs["android"], "Write the signing key to a temporary file")
        script = step["run"] + '\nstat -c %a "$ANDROID_KEYSTORE_PATH"\ncat "$ANDROID_KEYSTORE_PATH"'
        done = bash('ANDROID_KEYSTORE_PATH="$RUNNER_TEMP/release.keystore"\n' + script, ANDROID_KEYSTORE_BASE64="a2V5\nMQ==\n")
        self.assertEqual(done.stdout, "600\nkey1")
        self.assertNotEqual(bash('ANDROID_KEYSTORE_PATH="$RUNNER_TEMP/k"\n' + step["run"], ANDROID_KEYSTORE_BASE64="?").returncode, 0)

    def test_the_passwords_are_stored_in_no_cache(self):
        run = named(self.jobs["android"], "Build the signed APK")["run"]
        self.assertTrue(run.startswith("./scripts/dev.sh build stable release "))
        self.assertLessEqual({"--no-daemon", "--no-configuration-cache", "--no-build-cache"}, set(run.split()))
        gradle = next(step for step in self.jobs["android"]["steps"] if "setup-gradle@" in step.get("uses", ""))
        self.assertIs(gradle["with"]["cache-read-only"], True)

    def test_no_output_can_contain_the_keys_alias(self):
        # GitHub drops an output with a secret's value in it, and the alias may well be the app's name.
        for job in self.jobs.values():
            self.assertNotIn("audio", str(job.get("outputs", "")).lower())

    def test_nothing_published_is_overwritten(self):
        publish = self.jobs["publish"]
        names = [step.get("name") for step in publish["steps"]]
        order = ("Check the downloaded APK", "Require the tag at the built commit", "Require a newer version than all published ones", "Create or resume the draft", "Publish the release")
        self.assertEqual([names.index(name) for name in order], sorted(map(names.index, order)))
        self.assertIn("release.py require-tag\ngh release edit", named(publish, "Publish the release")["run"])
        draft = named(publish, "Create or resume the draft")
        self.assertEqual(draft["env"], {"HAS_DRAFT": "${{ steps.newest.outputs.draft }}"})
        for has_draft, called in (("true", "edit"), ("false", "create")):
            done = bash('gh() { echo "called $2"; }\n' + draft["run"], HAS_DRAFT=has_draft, RELEASE_TAG="v0.1.0", VERSION="0.1.0")
            with self.subTest(has_draft):
                self.assertEqual(re.findall(r"called (\w+)", done.stdout), [called, "upload"])


@unittest.skipIf(yaml is None, "PyYAML is not installed; CI runs these.")
class ContractTest(unittest.TestCase):
    def test_the_workflows_and_the_documentation_use_the_same_names(self):
        documentation = (ROOT / "docs" / "releases.md").read_text(encoding="utf-8")
        for name in ("audio-<version>.apk", "audio-<version>.apk.sha256", "audio-release.json", "RELEASES_ENABLED", *SECRETS):
            with self.subTest(name):
                self.assertIn(f"`{name}`", documentation)
        upload = named(load("release.yml")["jobs"]["publish"], "Create or resume the draft")["run"]
        self.assertEqual(
            re.findall(r"release-assets/([^\s\"]+)", upload),
            ["audio-$VERSION.apk", "audio-$VERSION.apk.sha256", "audio-release.json"],
        )


if __name__ == "__main__":
    unittest.main()
