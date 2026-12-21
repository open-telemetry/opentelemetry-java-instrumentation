import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import backport


class BackportTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.runner_temp = Path(temp.name) / "runner"
        self.runner_temp.mkdir()
        self.output = self.runner_temp / "output"
        env = patch.dict(
            os.environ,
            {
                "GIT_CONFIG_COUNT": "0",
                "GITHUB_REF_NAME": "maintenance/v2.x",
                "GITHUB_REF_TYPE": "branch",
                "GITHUB_OUTPUT": str(self.output),
                "RUNNER_TEMP": str(self.runner_temp),
            },
        )
        env.start()
        self.addCleanup(env.stop)
        self.addCleanup(os.chdir, Path.cwd())
        checkout = Path(temp.name) / "checkout"
        checkout.mkdir()
        os.chdir(checkout)
        self.git("init", "--quiet")
        self.git("config", "user.name", "Backport Test")
        self.git("config", "user.email", "test@example.invalid")
        self.git("config", "commit.gpgsign", "false")
        self.base = self.commit("base\n")
        self.source = self.commit("from main\n")
        self.git("checkout", "--detach", self.base)

    def git(self, *args):
        return subprocess.check_output(["git", *args], stderr=subprocess.PIPE).decode().strip()

    def stage_file(self, name, text):
        path = Path(name)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
        self.git("add", name)

    def commit(self, text):
        self.stage_file("changed.txt", text)
        self.git("commit", "-m", text.strip())
        return self.git("rev-parse", "HEAD")

    def assert_manual_backport(self):
        with self.assertRaisesRegex(ValueError, r"Changes under \.github/ require a manual backport"):
            backport.pick(self.source)

    def test_only_a_real_conflict_can_request_assistance(self):
        self.assertEqual(backport.pick(self.source), "clean")
        with self.assertRaisesRegex(ValueError, "without merge conflicts"):
            backport.pick(self.source)
        self.git("cherry-pick", "--abort")

        self.git("checkout", "--detach", self.base)
        self.commit("from maintenance\n")
        self.assertEqual(backport.pick(self.source), "conflict")
        with self.assertRaisesRegex(ValueError, "Unresolved conflicts"):
            backport.check_staged()

    def test_conflict_requires_manual_backport_if_source_touched_github(self):
        self.stage_file(".github/config.yml", "name: example\n")
        self.source = self.commit("from main with config\n")
        self.git("checkout", "--detach", self.base)
        self.assertEqual(backport.pick(self.source), "clean")

        self.git("checkout", "--detach", self.base)
        self.stage_file(".github/config.yml", "name: example\n")
        self.commit("from maintenance\n")
        self.assert_manual_backport()
        self.assertEqual(self.git("diff", "HEAD", "--name-only", "--", ".github/"), "")

    def test_conflict_requires_manual_backport_if_pick_changes_github(self):
        self.stage_file("config.yml", "name: example\n")
        base = self.commit("with config\n")
        self.stage_file("config.yml", "name: updated\n")
        self.source = self.commit("from main\n")

        self.git("checkout", "--detach", base)
        Path(".github").mkdir()
        self.git("mv", "config.yml", ".github/config.yml")
        self.commit("from maintenance\n")
        self.assert_manual_backport()
        self.assertEqual(
            self.git("diff", "HEAD", "--name-only", "--", ".github/"), ".github/config.yml"
        )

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

    def test_inspect_emits_clean_result_and_prepare_replays_the_pick(self):
        remote = self.runner_temp / "origin.git"
        self.git("clone", "--bare", Path.cwd(), remote)
        self.git("remote", "add", "origin", remote.as_uri())
        with patch.object(backport, "merged_commit", return_value=self.source) as merged_commit:
            backport.inspect("42")
        merged_commit.assert_called_once_with("42")
        self.assertEqual(self.output.read_text(), f"commit={self.source}\nresult=clean\n")

        self.git("checkout", "--detach", self.base)
        backport.prepare("42", self.source, "clean")
        self.assertEqual(self.git("show", "HEAD:changed.txt"), "from main")
        self.assertEqual(
            (self.runner_temp / "backport-body.md").read_text(),
            "Clean cherry-pick of #42 to the `maintenance/v2.x` branch.\n",
        )

    def test_inspect_rejects_bad_inputs_before_looking_up_the_pr(self):
        with patch.object(backport, "merged_commit") as merged_commit:
            with self.assertRaisesRegex(ValueError, "Enter a pull request number"):
                backport.inspect("42\nresult=clean")
            with patch.dict(os.environ, {"GITHUB_REF_TYPE": "tag"}):
                with self.assertRaisesRegex(ValueError, "only be run against"):
                    backport.inspect("42")
        merged_commit.assert_not_called()
        self.assertFalse(self.output.exists())

    def test_resolve_exports_patch_that_prepare_can_publish(self):
        target = self.commit("from maintenance\n")
        backport.resolve(self.source, recreate=True)

        run = subprocess.run
        work = self.runner_temp / "backport"

        def fake_copilot(args, **kwargs):
            if args[:3] != ["timeout", "45m", "copilot"]:
                return run(args, **kwargs)
            self.stage_file("changed.txt", "adapted to maintenance\n")
            (work / "report.txt").write_text("READY\nValidated the adaptation.\n")
            return subprocess.CompletedProcess(args, 0)

        with patch.dict(os.environ, {"GITHUB_SHA": target}):
            with patch.object(backport.subprocess, "run", side_effect=fake_copilot):
                backport.resolve(self.source, recreate=False)
        self.assertEqual(self.git("rev-parse", "HEAD"), target)
        self.assertEqual(self.git("rev-parse", "CHERRY_PICK_HEAD"), self.source)

        publish = self.runner_temp / "publish"
        self.git("worktree", "add", "--detach", publish, target)
        os.chdir(publish)
        backport.prepare("42", self.source, "conflict")
        self.assertEqual(self.git("show", "HEAD:changed.txt"), "adapted to maintenance")
        self.assertEqual(self.git("rev-parse", "HEAD^"), target)
        self.assertIn(
            f"(cherry picked from commit {self.source})", self.git("log", "-1", "--format=%B")
        )
        self.assertIn(
            "\n\n    Validated the adaptation.\n",
            (self.runner_temp / "backport-body.md").read_text(),
        )

    def test_resolve_does_not_export_if_copilot_ends_the_pick(self):
        target = self.commit("from maintenance\n")
        backport.resolve(self.source, recreate=True)
        run = subprocess.run

        def fake_copilot(args, **kwargs):
            if args[:3] != ["timeout", "45m", "copilot"]:
                return run(args, **kwargs)
            self.git("cherry-pick", "--quit")
            return subprocess.CompletedProcess(args, 0)

        with patch.dict(os.environ, {"GITHUB_SHA": target}):
            with patch.object(backport.subprocess, "run", side_effect=fake_copilot):
                with self.assertRaisesRegex(ValueError, "ended the cherry-pick"):
                    backport.resolve(self.source, recreate=False)
        self.assertFalse((self.runner_temp / "backport" / "backport.patch").exists())

    def test_prepare_rejects_disallowed_patch_independently_of_the_report(self):
        work = self.runner_temp / "backport"
        work.mkdir()
        self.stage_file(".github/config.yml", "name: example\n")
        (work / "backport.patch").write_bytes(backport.git("diff", "--cached", "--binary"))
        (work / "report.txt").write_text("READY\nClaimed validation.\n")
        self.git("rm", "-f", ".github/config.yml")
        with self.assertRaisesRegex(ValueError, r"Changes under \.github/"):
            backport.prepare("42", self.source, "conflict")
        self.assertEqual(self.git("rev-parse", "HEAD"), self.base)


if __name__ == "__main__":
    unittest.main()
