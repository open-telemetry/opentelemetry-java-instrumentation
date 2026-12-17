import importlib.util
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock


MODULE_PATH = Path(__file__).with_name("classify.py")
SPEC = importlib.util.spec_from_file_location("draft_release_notes_classify", MODULE_PATH)
classify = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
sys.modules[SPEC.name] = classify
SPEC.loader.exec_module(classify)

PROPERTY_DEPRECATIONS = """diff --git a/instrumentation/example/metadata.yaml b/instrumentation/example/metadata.yaml
   - name: otel.example.headers
+    description: "Deprecated: use `otel.example.headers.included` instead."
   - name: otel.example.metrics
+    description: "Deprecated: use `otel.example.metrics.enabled` instead."
"""


class PreclassifyTest(unittest.TestCase):
    def test_does_not_omit_runtime_prs_with_hand_written_changelog_entries(self):
        with tempfile.TemporaryDirectory() as directory:
            bundle = classify.PrBundle(
                pr=123,
                dir=Path(directory),
                release_revision="abc123",
                meta={
                    "files": [
                        {"path": "CHANGELOG.md"},
                        {"path": "instrumentation/example/src/main/java/Example.java"},
                    ],
                    "labels": [],
                    "touches_src_main": True,
                },
                diff="",
            )

            result = classify.preclassify(bundle)

        self.assertIsNone(result)

    def test_changed_paths_accepts_git_fallback_strings(self):
        with tempfile.TemporaryDirectory() as directory:
            bundle = classify.PrBundle(
                pr=123,
                dir=Path(directory),
                release_revision="abc123",
                meta={"files": ["CHANGELOG.md"]},
                diff="",
            )

            self.assertEqual(classify.changed_paths(bundle), ["CHANGELOG.md"])

    def test_build_prompt_accepts_git_fallback_strings(self):
        with tempfile.TemporaryDirectory() as directory:
            bundle = classify.PrBundle(
                pr=123,
                dir=Path(directory),
                release_revision="abc123",
                meta={"files": ["instrumentation/example/src/main/java/Example.java"]},
                diff="+runtime change\n",
            )

            prompt = classify.build_prompt(bundle, "rules")

        self.assertIn(
            "  - instrumentation/example/src/main/java/Example.java",
            prompt,
        )

    def test_either_release_revision_invalidates_reused_pr_decision(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            pr = root / "prs" / "123"
            pr.mkdir(parents=True)
            (pr / "meta.json").write_text('{"commit_hash": "abc123"}', encoding="utf-8")
            (pr / "patch.diff").write_text("diff --git a/Foo.java b/Foo.java\n", encoding="utf-8")
            fingerprints = []
            with mock.patch.object(classify, "BUNDLE_ROOT", root / "prs"):
                for previous, revision in (
                    (None, "a" * 40),
                    ("b" * 40, "a" * 40),
                    ("b" * 40, "c" * 40),
                ):
                    (root / "manifest.json").write_text(
                        json.dumps({
                            "previous_release_revision": previous,
                            "release_revision": revision,
                        }),
                        encoding="utf-8",
                    )
                    [bundle] = classify.iter_bundles()
                    prompt = classify.build_prompt(bundle, "rules")
                    self.assertIn(f"Release revision: {revision}", prompt)
                    self.assertIn(
                        f"Previous release revision: {previous or 'none (first release)'}", prompt
                    )
                    fingerprints.append(classify.classifier_fingerprint(bundle, "rules"))

            self.assertEqual(len(set(fingerprints)), 3)

    def test_renders_both_migrations_for_one_pr(self):
        decision = {
            "decision": "include",
            "entries": [
                {"section": "breaking-stable", "bullet": "Set the query text property."},
                {"section": "breaking-non-stable", "bullet": "Call the builder method."},
            ],
            "surface": "MongoDB spans",
            "user_visible_effect": "Query text capture requires opt-in.",
            "evidence": "diff evidence",
        }

        self.assertEqual(classify.validate(decision), [])
        markdown = classify.render_markdown(123, decision)
        self.assertIn("breaking-stable: Set the query text property.", markdown)
        self.assertIn("breaking-non-stable: Call the builder method.", markdown)

    def test_repairs_cached_decision_missing_release_revisions(self):
        with tempfile.TemporaryDirectory() as directory:
            bundle = classify.PrBundle(123, Path(directory), {}, "", release_revision="abc123")
            args = mock.Mock(rules="rules", force=False)
            cached = classify.preclassify(bundle)
            cached["pr"] = bundle.pr
            cached["classifier_fingerprint"] = classify.classifier_fingerprint(bundle, args.rules)
            path = bundle.dir / "decision.json"
            path.write_text(json.dumps(cached), encoding="utf-8")

            classify.process_one(bundle, args)
            saved = json.loads(path.read_text(encoding="utf-8"))
            self.assertIsNone(saved["previous_release_revision"])
            self.assertEqual(saved["release_revision"], "abc123")
            self.assertEqual(classify.process_one(bundle, args)[0], "skip")

    def test_include_requires_entries_and_omit_forbids_them(self):
        decision = {
            "decision": "omit",
            "entries": [],
            "surface": "internal",
            "user_visible_effect": "none",
            "evidence": "diff evidence",
        }
        self.assertEqual(classify.validate(decision), [])
        self.assertIn(
            "at least one entry required for include",
            classify.validate({**decision, "decision": "include"}),
        )
        decision["entries"] = [{"section": "enhancements", "bullet": "Add an attribute."}]
        self.assertIn("entries must be empty for omit", classify.validate(decision))

    def test_release_context_detects_rewrite_of_new_api(self):
        diff = """- \t+++  NEW METHOD: PUBLIC java.util.Collection names()
+ \t+++  NEW METHOD: PUBLIC java.lang.Iterable names()
"""

        self.assertIn("both the old and new signatures as NEW", classify.release_context_for(diff))

    def test_deprecation_validation_rejects_extra_compatibility_commentary(self):
        decision = {
            "decision": "include",
            "entries": [
                {"section": "enhancements", "bullet": "Add an attribute."},
                {
                    "section": "deprecations",
                    "bullet": (
                        "Deprecate `old` in favor of `new`. "
                        "The deprecated property still matches exact names."
                    ),
                },
            ],
            "evidence": "diff evidence",
        }

        self.assertIn(
            'deprecation bullet must omit "the deprecated "',
            classify.validate(decision),
        )

    def test_deprecation_validation_rejects_declarative_config_alternative(self):
        decision = {
            "decision": "include",
            "entries": [
                {
                    "section": "deprecations",
                    "bullet": (
                        "Deprecate `old` in favor of `new` or equivalent declarative "
                        "instrumentation configuration."
                    ),
                },
            ],
            "evidence": "diff evidence",
        }

        self.assertIn(
            'deprecation bullet must omit "declarative instrumentation configuration"',
            classify.validate(decision),
        )

    def test_added_runtime_deprecation_notice_is_detected(self):
        self.assertTrue(
            classify.adds_deprecation_notice(
                "diff --git a/src/main/java/Example.java b/src/main/java/Example.java\n"
                "+logger.warn(\"old.property is deprecated\");\n"
            )
        )

    def test_release_context_calls_out_possible_deprecation(self):
        diff = (
            "diff --git a/src/main/java/Example.java b/src/main/java/Example.java\n"
            "+@Deprecated\n"
        )

        self.assertIn("adds a deprecation declaration", classify.release_context_for(diff))

    def test_readme_deprecation_uses_its_own_row(self):
        diff = """diff --git a/instrumentation/example/README.md b/instrumentation/example/README.md
-| `otel.example.capture` | String | | Keys to capture. |
+| `otel.example.excluded` | String | | Keys to exclude. |
+| `otel.example.capture` | String | | Deprecated: use `otel.example.included` instead. |
"""
        self.assertEqual(
            classify.deprecated_property_migrations(diff),
            [("otel.example.capture", "otel.example.included")],
        )

    def test_existing_deprecations_and_fixtures_do_not_require_migrations(self):
        diff = """diff --git a/instrumentation/example/README.md b/instrumentation/example/README.md
-| `otel.example.old` | String | | Deprecated: use `otel.example.new`. |
+| `otel.example.old` | String | | Deprecated: use `otel.example.new` instead. |
diff --git a/instrumentation/example/metadata.yaml b/instrumentation/example/metadata.yaml
   - name: otel.example.other
     description: >
-      Deprecated: use `otel.example.replacement`.
+      Deprecated: use `otel.example.replacement` instead.
@@ -50,1 +50,2 @@
     description: >
+      Deprecated: use `otel.example.unrelated` instead.
diff --git a/instrumentation/example/src/test/resources/metadata.yaml b/instrumentation/example/src/test/resources/metadata.yaml
+  - name: otel.example.fixture
+    description: "Deprecated: use `otel.example.fake` instead."
"""
        self.assertEqual(classify.deprecated_property_migrations(diff), [])

    def test_config_only_deprecations_reject_crossed_replacements(self):
        bundle = classify.PrBundle(
            123, Path("."), {}, PROPERTY_DEPRECATIONS, release_revision="abc123"
        )

        def entry(old, new):
            return {
                "section": "deprecations",
                "bullet": f"Deprecate `otel.example.{old}` in favor of `otel.example.{new}`.",
            }

        decision = {
            "decision": "include",
            "entries": [entry("headers", "metrics.enabled"), entry("metrics", "headers.included")],
            "surface": "configuration",
            "user_visible_effect": "Header and metrics properties deprecated.",
            "evidence": "diff evidence",
        }
        self.assertEqual(
            classify.validate(decision, bundle),
            [
                "name `otel.example.headers` and `otel.example.headers.included` "
                "in the same deprecation bullet",
                "name `otel.example.metrics` and `otel.example.metrics.enabled` "
                "in the same deprecation bullet",
            ],
        )
        decision["entries"] = [
            entry("headers", "headers.included"),
            entry("metrics", "metrics.enabled"),
        ]
        self.assertEqual(classify.validate(decision, bundle), [])
        context = classify.release_context_for(bundle.diff)
        self.assertIn("`otel.example.headers` to `otel.example.headers.included`", context)
        self.assertIn("`otel.example.metrics` to `otel.example.metrics.enabled`", context)

    def test_independent_deprecations_can_use_separate_bullets(self):
        diff = PROPERTY_DEPRECATIONS + """\
diff --git a/example/internal/Experimental.java b/example/internal/Experimental.java
+  @Deprecated
   public static void setCaptureHeaders(Builder builder, String headers) {
@@ -40,1 +41,2 @@
+  @Deprecated
   public static void enableMetrics(Builder builder, boolean enabled) {
"""
        bundle = classify.PrBundle(123, Path("."), {}, diff, release_revision="abc123")
        decision = {
            "decision": "include",
            "entries": [
                {
                    "section": "deprecations",
                    "bullet": (
                        "Deprecate `setCaptureHeaders` and `otel.example.headers` "
                        "in favor of `setHeaders` and `otel.example.headers.included`."
                    ),
                },
                {
                    "section": "deprecations",
                    "bullet": (
                        "Deprecate `enableMetrics` and `otel.example.metrics` "
                        "in favor of `setMetricsEnabled` and `otel.example.metrics.enabled`."
                    ),
                },
            ],
            "surface": "Experimental",
            "user_visible_effect": "Header capture and metrics settings deprecated.",
            "evidence": "diff evidence",
        }

        self.assertEqual(classify.validate(decision, bundle), [])
        decision["entries"][1]["bullet"] = (
            "Deprecate `other` in favor of `otel.example.metrics.enabled`."
        )
        self.assertEqual(
            classify.validate(decision, bundle),
            [
                "deprecation bullet must name `enableMetrics(...)`",
                "deprecation bullet must name `otel.example.metrics`",
            ],
        )

    def test_deprecated_experimental_method_must_be_named(self):
        diff = """diff --git a/instrumentation/example/metadata.yaml b/instrumentation/example/metadata.yaml
     otel.instrumentation.example.old:
       name: otel.instrumentation.example.old
       description: |
+        Deprecated: use `otel.instrumentation.example.new` instead.
diff --git a/module/src/main/java/example/internal/Experimental.java b/module/src/main/java/example/internal/Experimental.java
+   * @deprecated Use replacement().
+   */
+  @Deprecated
   public static void oldMethod(Builder builder, boolean enabled) {
"""
        with tempfile.TemporaryDirectory() as directory:
            bundle = classify.PrBundle(
                pr=123,
                dir=Path(directory),
                release_revision="abc123",
                meta={},
                diff=diff,
            )
            decision = {
                "decision": "include",
                "entries": [
                    {
                        "section": "deprecations",
                        "bullet": "Deprecate `old.property` in favor of `new.property`.",
                    },
                ],
                "surface": "Experimental",
                "user_visible_effect": "Method and property deprecated.",
                "evidence": "diff evidence",
            }

            self.assertIn(
                "deprecation bullet must name `oldMethod(...)`",
                classify.validate(decision, bundle),
            )
            self.assertIn(
                "deprecation bullet must name `otel.instrumentation.example.old`",
                classify.validate(decision, bundle),
            )
            self.assertIn(
                "deprecation bullet must name `otel.instrumentation.example.new`",
                classify.validate(decision, bundle),
            )
            decision["entries"][0]["bullet"] = "Deprecate `oldMethod` in favor of `replacement`."
            decision["entries"].append({
                "section": "deprecations",
                "bullet": (
                    "Deprecate `otel.instrumentation.example.old` in favor of "
                    "`otel.instrumentation.example.new`."
                ),
            })
            self.assertEqual(classify.validate(decision, bundle), [])
            decision["entries"][0]["bullet"] = (
                "Deprecate `oldMethod` in favor of `otel.instrumentation.example.new`."
            )
            decision["entries"][1]["bullet"] = (
                "Deprecate `otel.instrumentation.example.old` in favor of `replacement`."
            )
            self.assertEqual(
                classify.validate(decision, bundle),
                [
                    "name `otel.instrumentation.example.old` and `otel.instrumentation.example.new` "
                    "in the same deprecation bullet"
                ],
            )

    def test_changelog_deprecation_does_not_drive_classification(self):
        self.assertFalse(
            classify.adds_deprecation_notice(
                "diff --git a/CHANGELOG.md b/CHANGELOG.md\n"
                "+- Deprecate `old.property` in favor of `new.property`.\n"
            )
        )

    def test_changelog_diff_is_removed_from_prompt_input(self):
        diff = """commit message
diff --git a/CHANGELOG.md b/CHANGELOG.md
+hand-written entry
diff --git a/src/main/java/Example.java b/src/main/java/Example.java
+runtime change
"""

        result = classify.strip_changelog_diff(diff)

        self.assertNotIn("hand-written entry", result)
        self.assertIn("runtime change", result)

    def test_commit_metadata_is_removed_from_prompt_input(self):
        diff = """commit abc
Author: Example <example@example.com>

Commit subject

diff --git a/src/main/java/Example.java b/src/main/java/Example.java
+runtime change
"""

        result = classify.strip_changelog_diff(diff)

        self.assertNotIn("Commit subject", result)
        self.assertNotIn("Author:", result)
        self.assertIn("runtime change", result)

    def test_compact_diff_keeps_deprecation_near_end(self):
        diff = (
            "diff --git a/src/main/java/Example.java b/src/main/java/Example.java\n"
            + (" context\n" * 100)
            + "+ * @deprecated Use replacement().\n"
            + "+ @Deprecated\n"
            + " public void oldMethod() {}\n"
        )

        result = classify.compact_diff(diff, 500)

        self.assertLessEqual(len(result), 500)
        self.assertIn("@Deprecated", result)
        self.assertIn("oldMethod", result)

    def test_truncated_prompt_points_to_full_pr_diff_not_release_range(self):
        commit = "a" * 40
        bundle = classify.PrBundle(
            pr=123,
            dir=Path("."),
            release_revision="b" * 40,
            meta={"commit_hash": commit},
            diff=(
                "diff --git a/Example.java b/Example.java\n"
                + " context\n" * 5000
                + '-config.getString("otel.example.old");\n'
                + '+config.getString("otel.example.new");\n'
            ),
        )

        prompt = classify.build_prompt(bundle, classify.load_rules())

        self.assertNotIn("otel.example.old", prompt)
        self.assertIn(
            f"git show --format= --unified=10 {commit} -- . ':(exclude)CHANGELOG.md'", prompt
        )
        self.assertLessEqual(classify.utf16_units(prompt), classify.MAX_PROMPT_UTF16_UNITS)

    def test_build_prompt_stays_below_windows_command_line_limit(self):
        with tempfile.TemporaryDirectory() as directory:
            bundle = classify.PrBundle(
                pr=123,
                dir=Path(directory),
                release_revision="abc123",
                meta={
                    "files": [
                        {
                            "path": "instrumentation/example/src/main/java/"
                            + ("VeryLongDirectory/" * 5)
                            + f"Example{index}.java",
                            "additions": 1,
                            "deletions": 0,
                        }
                        for index in range(50)
                    ]
                },
                diff="+runtime change\n" * 5_000,
            )

            prompt = classify.build_prompt(bundle, "rules")

        self.assertLessEqual(
            classify.utf16_units(prompt),
            classify.MAX_PROMPT_UTF16_UNITS,
        )

    def test_build_prompt_counts_supplementary_unicode_as_two_utf16_units(self):
        with tempfile.TemporaryDirectory() as directory:
            bundle = classify.PrBundle(
                pr=123,
                dir=Path(directory),
                release_revision="abc123",
                meta={"files": []},
                diff="+😀\n" * 20_000,
            )

            prompt = classify.build_prompt(bundle, "rules")

        self.assertLessEqual(
            classify.utf16_units(prompt),
            classify.MAX_PROMPT_UTF16_UNITS,
        )

    def test_classifier_fingerprint_changes_with_rules(self):
        with tempfile.TemporaryDirectory() as directory:
            bundle = classify.PrBundle(
                pr=123,
                dir=Path(directory),
                release_revision="abc123",
                meta={"commit_hash": "abc"},
                diff="+runtime change\n",
            )

            first = classify.classifier_fingerprint(bundle, "first rules")
            second = classify.classifier_fingerprint(bundle, "second rules")

        self.assertNotEqual(first, second)

    def test_classifier_fingerprint_changes_with_model(self):
        with tempfile.TemporaryDirectory() as directory:
            bundle = classify.PrBundle(
                pr=123,
                dir=Path(directory),
                release_revision="abc123",
                meta={"commit_hash": "abc"},
                diff="+runtime change\n",
            )

            with mock.patch.dict("os.environ", {"CLASSIFY_MODEL": "model-a"}):
                first = classify.classifier_fingerprint(bundle, "rules")
            with mock.patch.dict("os.environ", {"CLASSIFY_MODEL": "model-b"}):
                second = classify.classifier_fingerprint(bundle, "rules")

        self.assertNotEqual(first, second)

    def test_validation_rejects_non_string_fields(self):
        decision = {
            "decision": "include",
            "entries": [{"section": "deprecations", "bullet": ["not", "a", "string"]}],
            "surface": [],
            "user_visible_effect": {},
            "evidence": ["not", "a", "string"],
        }

        errors = classify.validate(decision)

        self.assertIn("surface must be a string", errors)
        self.assertIn("user_visible_effect must be a string", errors)
        self.assertIn("bullet required for include", errors)
        self.assertIn("evidence required", errors)

    def test_validation_rejects_embedded_pr_link(self):
        decision = {
            "decision": "include",
            "entries": [
                {
                    "section": "enhancements",
                    "bullet": (
                        "Add an example.\n"
                        "  ([#123](https://github.com/open-telemetry/"
                        "opentelemetry-java-instrumentation/pull/123))"
                    ),
                },
            ],
            "surface": "example",
            "user_visible_effect": "example",
            "evidence": "diff evidence",
        }

        errors = classify.validate(decision)

        self.assertIn("bullet must be a single line without a PR link", errors)
        self.assertIn("bullet must not include a PR link", errors)


if __name__ == "__main__":
    unittest.main()
