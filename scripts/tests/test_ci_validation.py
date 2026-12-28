"""scripts/ci-validation.sh, which decides whether a pull request may merge. GitHub's answers stand in."""

import os
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "ci-validation.sh"

# Applies the query's own filter to the conclusions in $CONCLUSIONS, once it has failed as often as asked.
FAKE_GH = """#!/usr/bin/env bash
echo call >> "$CALLS"
[[ $(wc -l < "$CALLS") -gt ${FAILURES:-0} ]] || exit 1
[[ "$*" == *'check_name=validation&'*'select(.conclusion == "success")'* ]] || exit 3
for conclusion in $CONCLUSIONS; do [[ $conclusion != success ]] || echo 1; done
"""
APPROVED = {"EVENT_NAME": "pull_request", "GATE_NAME": "validation", "MERGE_APPROVED": "true", "PR_APPROVED_NOW": "true"}
WAITING = {"EVENT_NAME": "pull_request", "GATE_NAME": "checks before approval", "MERGE_APPROVED": "false"}


class CiValidationTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.calls = Path(folder.name, "calls")
        gh = Path(folder.name, "gh")
        gh.write_text(FAKE_GH, encoding="utf-8")
        gh.chmod(0o755)
        self.env = {"PATH": f"{folder.name}:{os.environ['PATH']}", "GITHUB_REPOSITORY": "o/r", "HEAD_SHA": "f00d", "RETRY_SECONDS": "0"}

    def run_script(self, *args, **env):
        env = {**self.env, "CALLS": str(self.calls), **env}
        self.calls.write_text("", encoding="utf-8")
        return subprocess.run(["bash", str(SCRIPT), *args], env=env, capture_output=True, text=True, timeout=30)

    def plan(self, event="pull_request", **env):
        done = self.run_script("plan", EVENT_NAME=event, **env)
        self.assertEqual(done.returncode, 0, done.stderr)
        return dict(line.split("=", 1) for line in done.stdout.splitlines())

    def passes(self, **env):
        return self.run_script(**env).returncode == 0

    def test_a_waiting_pull_request_reports_its_checks_under_another_name(self):
        self.assertEqual(self.plan(EVENT_ACTION="synchronize"), {"name": "checks before approval", "tested": "false"})

    def test_an_approved_pull_request_and_main_report_validation(self):
        self.assertEqual(self.plan(EVENT_ACTION="labeled", MERGE_APPROVED="true")["name"], "validation")
        self.assertEqual(self.plan("push", REF="refs/heads/main")["name"], "validation")

    def test_a_run_by_hand_never_validates_a_branch(self):
        self.assertEqual(self.plan("workflow_dispatch", REF="refs/heads/feat/x")["name"], "checks before approval")
        self.assertEqual(self.plan("workflow_dispatch", REF="refs/heads/main")["name"], "validation")

    def test_a_pass_is_taken_back_once_the_approval_is_gone(self):
        for action in ("unlabeled", "reopened", "synchronize"):
            with self.subTest(action):
                plan = self.plan(EVENT_ACTION=action, CONCLUSIONS="failure success")
                self.assertEqual(plan, {"name": "validation", "tested": "true"})
        self.assertEqual(self.plan(EVENT_ACTION="unlabeled", CONCLUSIONS="failure"), {"name": "validation", "tested": "false"})

    def test_it_asks_github_again_and_then_fails(self):
        self.assertEqual(self.plan(EVENT_ACTION="opened", FAILURES="2")["name"], "checks before approval")
        self.assertNotEqual(self.run_script("plan", EVENT_NAME="pull_request", FAILURES="3").returncode, 0)

    def test_only_a_passed_check_passes(self):
        for gate in (APPROVED, WAITING, {"EVENT_NAME": "push", "GATE_NAME": "validation"}):
            for result in ("success", "failure", "cancelled", "skipped", ""):
                with self.subTest(gate=gate, result=result):
                    self.assertEqual(self.passes(**gate, CHECK_RESULT=result), result == "success")

    def test_validation_needs_the_approval_then_and_now(self):
        for missing in ({"MERGE_APPROVED": "false"}, {"PR_APPROVED_NOW": "false"}, {"PR_APPROVED_NOW": ""}, {"GATE_NAME": ""}):
            with self.subTest(missing):
                self.assertFalse(self.passes(**{**APPROVED, "CHECK_RESULT": "success", **missing}))

    def test_an_unknown_event_fails(self):
        self.assertFalse(self.passes(EVENT_NAME="merge_group", GATE_NAME="validation", CHECK_RESULT="success"))


if __name__ == "__main__":
    unittest.main()
