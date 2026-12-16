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

    def test_groups_entries_from_the_same_pr_in_canonical_order(self):
        decision = {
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
        with (
            tempfile.TemporaryDirectory() as directory,
            mock.patch.object(merge, "BUNDLE_ROOT", Path(directory)),
            mock.patch.object(sys, "argv", ["merge.py"]),
            mock.patch.object(sys, "stdout", new_callable=io.StringIO) as output,
        ):
            pr = Path(directory) / "123"
            pr.mkdir()
            (pr / "decision.json").write_text(json.dumps(decision), encoding="utf-8")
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

    def test_old_decision_stops_splice_before_changing_the_changelog(self):
        with (
            tempfile.TemporaryDirectory() as directory,
            mock.patch.object(merge, "BUNDLE_ROOT", Path(directory)),
            mock.patch.object(merge, "CHANGELOG", Path(directory) / "CHANGELOG.md"),
            mock.patch.object(sys, "argv", ["merge.py", "--splice"]),
        ):
            pr = Path(directory) / "123"
            pr.mkdir()
            (pr / "decision.json").write_text(
                '{"decision":"include","section":"breaking","bullet":"Remove an alpha API."}',
                encoding="utf-8",
            )
            original = "## Unreleased\n\n- Keep this note.\n"
            merge.CHANGELOG.write_text(original, encoding="utf-8")
            with self.assertRaisesRegex(SystemExit, "#123: .*entries.*rerun classify.py"):
                merge.main()
            self.assertEqual(merge.CHANGELOG.read_text(encoding="utf-8"), original)


if __name__ == "__main__":
    unittest.main()
