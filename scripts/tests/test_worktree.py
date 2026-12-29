"""worktree.sh, tried out on a throwaway repository: above all that it never deletes unsaved work."""

import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "worktree.sh"


class WorktreeTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        identity = {f"GIT_{who}_{what}": "a@example.org" for who in ("AUTHOR", "COMMITTER") for what in ("NAME", "EMAIL")}
        self.env = {**os.environ, **identity, "GIT_CONFIG_GLOBAL": "/dev/null"}
        self.primary = self.root / "swell"
        self.git(self.root, "init", "-q", "-b", "main", str(self.primary))
        (self.primary / "scripts").mkdir()
        shutil.copy(SCRIPT, self.primary / "scripts")
        (self.primary / ".gitignore").write_text("build/\nlocal.properties\n")
        self.git(self.primary, "add", ".")
        self.git(self.primary, "commit", "-qm", "first")

    def git(self, where: Path, *args: str) -> str:
        return subprocess.run(["git", "-C", str(where), *args], env=self.env, check=True, capture_output=True, text=True).stdout

    def worktree(self, checkout: Path, *args: str) -> tuple[int, str]:
        command = [str(checkout / "scripts/worktree.sh"), *args]
        done = subprocess.run(
            command, env=self.env, cwd=checkout, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True
        )
        return done.returncode, done.stdout

    def create(self, branch: str) -> Path:
        code, output = self.worktree(self.primary, "create", branch)
        self.assertEqual(code, 0, output)
        return self.root / f"swell-{branch.replace('/', '-')}"

    def test_a_worktree_removes_itself_with_its_build_output_and_keeps_the_branch(self):
        created = self.create("feat/x")
        self.assertEqual(self.git(created, "branch", "--show-current"), "feat/x\n")
        (created / "app/build").mkdir(parents=True)
        (created / "app/build/a.apk").touch()
        code, output = self.worktree(created, "self-remove", "-y")
        self.assertEqual(code, 0, output)
        self.assertFalse(created.exists())
        self.assertIn("feat/x", self.git(self.primary, "branch"))

    def test_it_refuses_unsaved_work(self):
        def edited(checkout):
            (checkout / ".gitignore").write_text("other\n")

        def staged(checkout):
            edited(checkout)
            self.git(checkout, "add", ".")

        def untracked(checkout):
            (checkout / "new.kt").touch()

        def local_configuration(checkout):
            (checkout / "local.properties").touch()

        for number, change in enumerate((edited, staged, untracked, local_configuration)):
            with self.subTest(change.__name__):
                created = self.create(f"feat/{number}")
                change(created)
                code, output = self.worktree(created, "self-remove", "-y")
                self.assertEqual(code, 1, output)
                self.assertIn("Refusing", output)
                self.assertTrue(created.exists())

    def test_it_refuses_commits_that_are_on_no_branch(self):
        created = self.create("feat/x")
        self.git(created, "checkout", "-q", "--detach")
        self.git(created, "commit", "-q", "--allow-empty", "-m", "adrift")
        code, output = self.worktree(created, "self-remove", "-y")
        self.assertEqual(code, 1, output)
        self.assertIn("adrift", output)
        self.git(created, "checkout", "-q", "--detach", "feat/x")
        self.assertEqual(self.worktree(created, "self-remove", "-y")[0], 0)

    def test_a_squash_merged_branch_is_kept_without_failing(self):
        created = self.create("feat/x")
        self.git(created, "commit", "-q", "--allow-empty", "-m", "merged as another commit")
        code, output = self.worktree(created, "self-remove", "-y", "--delete-branch")
        self.assertEqual(code, 0, output)
        self.assertIn("Branch preserved: feat/x", output)

    def test_a_branch_may_be_called_like_a_folder(self):
        created = self.create("scripts")
        self.assertEqual(self.worktree(self.primary, "remove", "scripts", "-y")[0], 0)
        self.assertFalse(created.exists())

    def test_paths_are_relative_to_where_it_is_called_from(self):
        script = "../scripts/worktree.sh"
        for args in (("create", "feat/x", "../../here"), ("remove", "../../here", "-y")):
            subprocess.run([script, *args], cwd=self.primary / "scripts", env=self.env, check=True, capture_output=True)
            self.assertEqual((self.root / "here").exists(), args[0] == "create")

    def test_it_refuses_the_primary_checkout(self):
        self.assertEqual(self.worktree(self.primary, "self-remove", "-y")[0], 1)
        self.assertTrue((self.primary / "scripts").exists())

    def test_without_an_answer_it_removes_nothing(self):
        created = self.create("feat/x")
        self.assertNotEqual(self.worktree(created, "self-remove")[0], 0)
        self.assertTrue(created.exists())

    def test_a_branch_that_only_origin_has_is_taken_from_there(self):
        self.git(self.root, "clone", "-q", "--bare", str(self.primary), "origin.git")
        self.git(self.primary, "remote", "add", "origin", str(self.root / "origin.git"))
        self.git(self.primary, "checkout", "-qb", "feat/theirs")
        self.git(self.primary, "commit", "-q", "--allow-empty", "-m", "theirs")
        self.git(self.primary, "push", "-q", "origin", "feat/theirs")
        self.git(self.primary, "checkout", "-q", "main")
        self.git(self.primary, "branch", "-qD", "feat/theirs")
        self.assertEqual(self.git(self.create("feat/theirs"), "log", "-1", "--format=%s"), "theirs\n")


if __name__ == "__main__":
    unittest.main()
