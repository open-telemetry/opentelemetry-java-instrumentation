import importlib.util
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock


MODULE_PATH = Path(__file__).with_name("merge.py")
SPEC = importlib.util.spec_from_file_location("draft_release_notes_merge", MODULE_PATH)
merge = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(merge)


class SpliceUnreleasedTest(unittest.TestCase):
    def test_replaces_existing_content(self):
        changelog = """# Changelog

## Unreleased

### 🚫 Deprecations

- Hand-written note without a PR link.

## Version 2.22.0

- Released entry.
"""
        grouped = {key: [] for key, _ in merge.SECTION_ORDER}
        grouped["enhancements"] = [{"pr": 11, "bullet": "Add generated behavior."}]

        result = merge.splice_unreleased(
            changelog,
            merge.render_generated_block(grouped),
        )

        self.assertNotIn("Hand-written note", result)
        self.assertIn("Add generated behavior.", result)
        self.assertIn("## Version 2.22.0", result)
        self.assertIn("- Released entry.", result)


class MergeDecisionsTest(unittest.TestCase):
    def setUp(self):
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.enterContext(mock.patch.object(merge, "BUNDLE_ROOT", root / "prs"))
        self.enterContext(mock.patch.object(merge, "CHANGELOG", root / "CHANGELOG.md"))
        self.path = merge.BUNDLE_ROOT / "123" / "decision.json"
        self.path.parent.mkdir(parents=True)
        revisions = {"previous_release_revision": None, "release_revision": "abc123"}
        (root / "manifest.json").write_text(json.dumps(revisions), encoding="utf-8")
        self.decision = {
            **revisions,
            "decision": "include",
            "entries": [
                {"section": "enhancements", "bullet": "Add an attribute."},
                {"section": "breaking-non-stable", "bullet": "Call the builder method."},
                {"section": "breaking-stable", "bullet": "Set the query text property."},
            ],
            "surface": "MongoDB spans",
            "user_visible_effect": "Query text capture requires opt-in.",
            "evidence": "diff evidence",
        }

    def test_groups_entries_from_the_same_pr_in_canonical_order(self):
        self.path.write_text(json.dumps(self.decision), encoding="utf-8")
        with (
            mock.patch.object(sys, "argv", ["merge.py"]),
            mock.patch.object(sys, "stdout", new_callable=io.StringIO) as output,
        ):
            self.assertEqual(merge.main(), 0)

        result = output.getvalue()
        stable = result.index("### ⚠️ Breaking changes\n")
        experimental = result.index(
            "### ⚠️ Breaking changes to non-stable APIs and experimental telemetry\n"
        )
        enhancements = result.index("### 📈 Enhancements")
        self.assertIn("Set the query text property.", result[stable:experimental])
        self.assertIn("Call the builder method.", result[experimental:enhancements])
        self.assertIn("Add an attribute.", result[enhancements:])
        self.assertEqual(result.count("([#123]("), 3)

    @mock.patch.object(sys, "argv", ["merge.py", "--splice"])
    def test_invalid_decision_stops_splice_before_changing_the_changelog(self):
        original = "## Unreleased\n\n- Keep this note.\n"
        merge.CHANGELOG.write_text(original, encoding="utf-8")
        missing_previous = self.decision.copy()
        del missing_previous["previous_release_revision"]
        for saved, reason in (
            ({"decision": "include", "section": "breaking", "bullet": "Remove an API."}, "entries"),
            (missing_previous, "release range"),
            ({**self.decision, "previous_release_revision": "def456"}, "release range"),
            ({**self.decision, "release_revision": "def456"}, "release range"),
        ):
            with self.subTest(saved=saved):
                self.path.write_text(json.dumps(saved), encoding="utf-8")
                with self.assertRaisesRegex(SystemExit, f"#123: .*{reason}.*rerun classify.py"):
                    merge.main()
                self.assertEqual(merge.CHANGELOG.read_text(encoding="utf-8"), original)


if __name__ == "__main__":
    unittest.main()
