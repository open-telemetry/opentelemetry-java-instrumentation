import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import backport


PICK = Path(__file__).resolve().with_name("pick.sh")


class BackportTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        env = patch.dict(os.environ, {"GIT_CONFIG_COUNT": "0"})
        env.start()
        self.addCleanup(env.stop)
        self.addCleanup(os.chdir, Path.cwd())
        os.chdir(temp.name)
        self.git("init", "--quiet")
        self.git("config", "user.name", "Backport Test")
        self.git("config", "user.email", "test@example.invalid")
        self.git("config", "commit.gpgsign", "false")
        self.base = self.commit("base\n")
        self.source = self.commit("from main\n")
        self.git("checkout", "--detach", self.base)

    def git(self, *args):
        return subprocess.check_output(["git", *args], stderr=subprocess.PIPE).decode().strip()

    def commit(self, text):
        Path("changed.txt").write_text(text, encoding="utf-8")
        self.git("add", "changed.txt")
        self.git("commit", "-m", text.strip())
        return self.git("rev-parse", "HEAD")

    def pick(self):
        return subprocess.run(
            ["bash", str(PICK), self.source], text=True, capture_output=True, check=False
        )

    def test_only_a_real_conflict_can_request_assistance(self):
        self.assertEqual(self.pick().stdout.strip(), "clean")
        result = self.pick()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("without merge conflicts", result.stderr)
        self.git("cherry-pick", "--abort")

        self.git("checkout", "--detach", self.base)
        self.commit("from maintenance\n")
        self.assertEqual(self.pick().stdout.strip(), "conflict")
        with self.assertRaisesRegex(ValueError, "Unresolved conflicts"):
            backport.check_staged()

    def test_related_staged_files_are_allowed_but_workflow_changes_are_not(self):
        Path("target-test.txt").write_text("Target branch regression test\n", encoding="utf-8")
        self.git("add", "target-test.txt")
        backport.check_staged()
        backport.check_worktree()

        Path(".github/workflows").mkdir(parents=True)
        Path(".github/workflows/changed.yml").write_text("name: changed\n", encoding="utf-8")
        self.git("add", ".github/workflows/changed.yml")
        with self.assertRaisesRegex(ValueError, r"Changes under \.github/"):
            backport.check_staged()

    def test_untracked_and_unstaged_files_are_rejected(self):
        path = Path("target-test.txt")
        path.write_text("New test\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "Stage all intended changes"):
            backport.check_worktree()
        self.git("add", str(path))
        path.write_text("Unstaged change\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "Stage all intended changes"):
            backport.check_worktree()

    def test_report_requires_success_and_renders_as_plain_text(self):
        path = Path("report.txt")
        path.write_text("BLOCKED\nTests could not run.\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "did not report a validated backport"):
            backport.report(path)
        path.write_text("READY\n@someone\n# Heading\nTests passed.\n", encoding="utf-8")
        self.assertEqual(backport.report(path), "    @someone\n    # Heading\n    Tests passed.\n")


if __name__ == "__main__":
    unittest.main()
