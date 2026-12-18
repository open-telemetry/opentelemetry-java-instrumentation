import json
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
        self.work = Path(temp.name) / "artifact"
        self.work.mkdir()
        repo = Path(temp.name) / "repo"
        repo.mkdir()
        env = patch.dict(os.environ, {
            "GIT_CONFIG_COUNT": "0",
            "GIT_CONFIG_GLOBAL": os.devnull,
            "GIT_CONFIG_SYSTEM": os.devnull,
        })
        env.start()
        self.addCleanup(env.stop)
        self.addCleanup(os.chdir, Path.cwd())
        os.chdir(repo)
        self.git("init", "--quiet")
        self.git("config", "user.name", "Backport Test")
        self.git("config", "user.email", "test@example.invalid")
        self.base = self.commit("base\n")
        self.source = self.commit("from main\n")
        self.git("checkout", "--detach", self.base)
        self.target = self.commit("from maintenance\n")

    def git(self, *args):
        return subprocess.check_output(["git", *args], stderr=subprocess.PIPE).strip()

    def commit(self, text):
        Path("changed.txt").write_text(text, encoding="utf-8")
        self.git("add", "changed.txt")
        self.git("commit", "-m", text.strip())
        return backport.oid("HEAD")

    def test_clean_pick_and_empty_pick(self):
        self.git("checkout", "--detach", self.base)
        self.assertEqual(backport.pick(self.source), "clean")
        self.assertEqual(Path("changed.txt").read_text(), "from main\n")
        with self.assertRaisesRegex(ValueError, "without merge conflicts"):
            backport.pick(self.source)

    def write_report(self, status="ready"):
        (self.work / "report.json").write_text(json.dumps({
            "status": status,
            "adaptations": "Preserve the target branch API.",
            "omissions": "None",
            "validation": "Test command: passed.",
        }), encoding="utf-8")

    def make_artifact(self, extra=None, status="ready"):
        self.assertEqual(backport.pick(self.source), "conflict")
        scope = backport.conflict_scope(self.source)
        with self.assertRaisesRegex(ValueError, "Unresolved index entries"):
            backport.validate_index(scope)
        Path("changed.txt").write_text("adapted for maintenance\n", encoding="utf-8")
        if extra:
            Path(extra).write_text("unexpected\n", encoding="utf-8")
        self.git("add", "-A")
        (self.work / "backport.patch").write_bytes(
            self.git("diff", "--cached", "--binary", "--full-index") + b"\n"
        )
        self.write_report(status)
        self.git("cherry-pick", "--abort")

    def test_prepare_assisted_commit_and_body(self):
        self.work.rmdir()
        run = subprocess.run

        def fake_copilot(args, **kwargs):
            if args[0] != "copilot":
                return run(args, **kwargs)
            self.assertEqual(self.git("rev-parse", "CHERRY_PICK_HEAD").decode(), self.source)
            self.assertIn(b"+from main", (self.work / "original.diff").read_bytes())
            self.assertEqual((self.work / "allowed-paths.txt").read_text(), "changed.txt\n")
            Path("changed.txt").write_text("adapted for maintenance\n", encoding="utf-8")
            self.git("add", "changed.txt")
            self.write_report()
            return subprocess.CompletedProcess(args, 0)

        with patch.object(subprocess, "run", side_effect=fake_copilot):
            backport.assist(self.source, self.work)
        self.git("cherry-pick", "--abort")
        body = self.work / "body.md"
        backport.prepare_assisted(self.source, self.work, body, "12", "maintenance/v2.x")
        self.assertEqual(backport.oid("HEAD^"), self.target)
        self.assertEqual(self.git("show", "HEAD:changed.txt"), b"adapted for maintenance")
        self.assertIn("Copilot-assisted backport of #12", body.read_text())
        self.assertIn("    Test command: passed.", body.read_text())

    def test_unexpected_changes_cannot_be_committed_by_publisher(self):
        self.make_artifact("unrelated.txt")
        with self.assertRaisesRegex(ValueError, "Unexpected changed paths.*unrelated.txt"):
            backport.prepare_assisted(
                self.source, self.work, self.work / "body.md", "12", "maintenance/v2.x"
            )
        self.assertEqual(backport.oid("HEAD"), self.target)

    def test_blocked_report_cannot_be_published(self):
        self.make_artifact(status="blocked")
        with self.assertRaisesRegex(ValueError, "did not report a validated backport"):
            backport.prepare_assisted(
                self.source, self.work, self.work / "body.md", "12", "maintenance/v2.x"
            )
        self.assertEqual(backport.oid("HEAD"), self.target)


if __name__ == "__main__":
    unittest.main()
