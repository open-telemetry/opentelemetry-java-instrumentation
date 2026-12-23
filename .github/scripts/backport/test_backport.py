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
        self.work = self.runner_temp / "backport"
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

    def test_staged_trailing_whitespace_is_allowed(self):
        self.git("config", "core.whitespace", "trailing-space,space-before-tab")
        self.stage_file("generated.txt", "Generated text \n")
        backport.check_staged()

    def test_staged_conflict_markers_are_rejected(self):
        self.stage_file("changed.txt", "<<<<<<< HEAD\nbase\n=======\nfrom main\n>>>>>>> source\n")
        with self.assertRaises(subprocess.CalledProcessError) as error:
            backport.check_staged()
        self.assertIn(b"leftover conflict marker", error.exception.output)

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
        body = (self.runner_temp / "backport-body.md").read_text()
        self.assertIn("#42", body)
        self.assertIn("`maintenance/v2.x`", body)

    def test_backport_branch_validation(self):
        for branch in ("maintenance/v2.x", "maintenance/v3.x", "release/v2.33.x"):
            with self.subTest(branch=branch):
                backport.validate_branch(branch, "branch")
        for branch, ref_type in (
            ("main", "branch"),
            ("2.x", "branch"),
            ("maintenance/2.x", "branch"),
            ("maintenance/vnext.x", "branch"),
            ("maintenance/v2.33.x", "branch"),
            ("release/v2.x", "branch"),
            ("maintenance/v2.x", "tag"),
        ):
            with self.subTest(branch=branch, ref_type=ref_type):
                with self.assertRaisesRegex(ValueError, "only be run against"):
                    backport.validate_branch(branch, ref_type)

    def test_inspect_rejects_bad_pr_number_before_looking_up_the_pr(self):
        with patch.object(backport, "merged_commit") as merged_commit:
            with self.assertRaisesRegex(ValueError, "Enter a pull request number"):
                backport.inspect("42\nresult=clean")
        merged_commit.assert_not_called()
        self.assertFalse(self.output.exists())

    def resolve_with(self, copilot_action):
        target = self.commit("from maintenance\n")
        backport.resolve(self.source, recreate=True)
        run = subprocess.run

        def fake_copilot(args, **kwargs):
            if args[:3] != ["timeout", "45m", "copilot"]:
                return run(args, **kwargs)
            copilot_action()
            return subprocess.CompletedProcess(args, 0)

        with patch.dict(os.environ, {"GITHUB_SHA": target}):
            with patch.object(backport.subprocess, "run", side_effect=fake_copilot):
                backport.resolve(self.source, recreate=False)
        return target

    def test_resolve_exports_patch_that_prepare_can_publish(self):
        def stage_adaptation():
            self.stage_file("changed.txt", "adapted to maintenance\n")
            self.stage_file("target-test.txt", "Target branch regression test\n")
            (self.work / "report.txt").write_text("READY\nValidated the adaptation.\n")

        target = self.resolve_with(stage_adaptation)
        self.assertEqual(self.git("rev-parse", "HEAD"), target)
        self.assertEqual(self.git("rev-parse", "CHERRY_PICK_HEAD"), self.source)

        publish = self.runner_temp / "publish"
        self.git("worktree", "add", "--detach", publish, target)
        os.chdir(publish)
        backport.prepare("42", self.source, "conflict")
        self.assertEqual(self.git("show", "HEAD:changed.txt"), "adapted to maintenance")
        self.assertEqual(self.git("show", "HEAD:target-test.txt"), "Target branch regression test")
        self.assertEqual(self.git("rev-parse", "HEAD^"), target)
        self.assertIn(
            f"(cherry picked from commit {self.source})", self.git("log", "-1", "--format=%B")
        )
        self.assertIn(
            "\n\n    Validated the adaptation.\n",
            (self.runner_temp / "backport-body.md").read_text(),
        )

    def test_resolve_does_not_export_if_copilot_ends_the_pick(self):
        with self.assertRaisesRegex(ValueError, "ended the cherry-pick"):
            self.resolve_with(lambda: self.git("cherry-pick", "--quit"))
        self.assertFalse((self.work / "backport.patch").exists())

    def test_prepare_rejects_disallowed_patch_independently_of_the_report(self):
        self.work.mkdir()
        workflow = ".github/workflows/changed.yml"
        self.stage_file(workflow, "name: example\n")
        (self.work / "backport.patch").write_bytes(backport.git("diff", "--cached", "--binary"))
        (self.work / "report.txt").write_text("READY\nClaimed validation.\n")
        self.git("rm", "-f", workflow)
        with self.assertRaisesRegex(ValueError, r"Changes under \.github/"):
            backport.prepare("42", self.source, "conflict")
        self.assertEqual(self.git("rev-parse", "HEAD"), self.base)


if __name__ == "__main__":
    unittest.main()
