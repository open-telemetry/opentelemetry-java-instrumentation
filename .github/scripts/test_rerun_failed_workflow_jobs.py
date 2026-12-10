import contextlib
import importlib.util
import io
import json
import os
import subprocess
import unittest
from pathlib import Path
from unittest import mock


SPEC = importlib.util.spec_from_file_location(
    "rerun_failed_workflow_jobs",
    Path(__file__).with_name("rerun-failed-workflow-jobs.py"),
)
rerun = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(rerun)


class WorkflowIssueTest(unittest.TestCase):
    def setUp(self):
        self.run = {
            "id": 123,
            "name": "Build (daily)",
            "run_number": 42,
            "run_attempt": 1,
            "status": "completed",
            "conclusion": "failure",
        }
        self.enterContext(mock.patch.dict(
            os.environ,
            {
                "GITHUB_REPOSITORY": "open-telemetry/opentelemetry-java-instrumentation",
                "WORKFLOW_RUN_ID": "123",
                "CREATE_WORKFLOW_FAILURE_ISSUE": "true",
            },
            clear=True,
        ))
        self.enterContext(contextlib.redirect_stdout(io.StringIO()))
        self.gh_get = self.enterContext(mock.patch.object(rerun, "gh_get"))
        self.command = self.enterContext(mock.patch.object(rerun.subprocess, "run"))
        self.command.return_value.stdout = "[]"

    def complete_run(self, failed_jobs=1):
        self.gh_get.side_effect = [
            self.run,
            {
                "jobs": [
                    {"id": number, "name": f"test-{number}", "conclusion": "failure"}
                    for number in range(failed_jobs)
                ],
            },
        ]
        rerun.main()

    def test_retried_failure_does_not_touch_issues(self):
        for attempt in (1, 2):
            with self.subTest(attempt=attempt):
                self.command.reset_mock()
                self.run["run_attempt"] = attempt
                self.complete_run(failed_jobs=5)
                self.command.assert_called_once_with(
                    [
                        "gh", "api", "--method", "POST",
                        "repos/open-telemetry/opentelemetry-java-instrumentation/"
                        "actions/runs/123/rerun-failed-jobs",
                    ],
                    check=True,
                )

    def test_terminal_failures_create_original_workflow_issue(self):
        for attempt, failed_jobs in ((3, 1), (1, 6)):
            with self.subTest(attempt=attempt, failed_jobs=failed_jobs):
                self.command.reset_mock()
                self.run["run_attempt"] = attempt
                self.complete_run(failed_jobs)
                self.assertEqual(self.command.call_count, 2)
                self.command.assert_called_with(
                    [
                        "gh", "issue", "create", "--repo",
                        "open-telemetry/opentelemetry-java-instrumentation",
                        "--title", "Workflow failed: Build (daily) (#42)",
                        "--body", "See [Build (daily) #42]"
                        "(https://github.com/open-telemetry/"
                        "opentelemetry-java-instrumentation/actions/runs/123).",
                    ],
                    check=True,
                )

    def test_terminal_failure_preserves_existing_issue_behavior(self):
        self.command.return_value.stdout = json.dumps([
            {"number": 7, "title": "Workflow failed: Build (daily) (#41)"},
        ])
        self.run["run_attempt"] = 3
        self.complete_run()
        self.assertEqual(self.command.call_count, 1)

        self.command.reset_mock()
        self.run["run_attempt"] = 1
        self.complete_run(failed_jobs=6)
        self.assertEqual(self.command.call_count, 2)
        self.assertEqual(self.command.call_args.args[0][:4], ["gh", "issue", "comment", "7"])

    def test_success_closes_matching_issue_including_after_retry(self):
        for attempt in (1, 2, 3):
            for title in ("Workflow failed: Build (daily)", "Workflow failed: Build (daily) (#41)"):
                with self.subTest(attempt=attempt, title=title):
                    self.command.reset_mock()
                    self.command.return_value.stdout = json.dumps([
                        {"number": 8, "title": "Workflow failed: Build (daily --no-build-cache)"},
                        {"number": 7, "title": title},
                    ])
                    self.run.update(conclusion="success", run_attempt=attempt)
                    self.complete_run()
                    self.gh_get.assert_called_once()
                    self.gh_get.reset_mock()
                    self.command.assert_called_with(
                        [
                            "gh", "issue", "close", "7", "--repo",
                            "open-telemetry/opentelemetry-java-instrumentation",
                        ],
                        check=True,
                        creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0,
                    )

    def test_success_without_matching_issue_does_not_modify_issues(self):
        self.run["conclusion"] = "success"
        self.command.return_value.stdout = json.dumps([
            {"number": 8, "title": "Workflow failed: Build (daily --no-build-cache)"},
        ])
        self.complete_run()
        self.assertEqual(self.command.call_count, 1)
        self.assertEqual(self.command.call_args.args[0][:3], ["gh", "issue", "list"])

    def test_issue_handling_disabled(self):
        os.environ.pop("CREATE_WORKFLOW_FAILURE_ISSUE")
        for conclusion, attempt, failed_jobs in (
            ("success", 2, 0), ("failure", 3, 1), ("failure", 1, 6),
        ):
            with self.subTest(conclusion=conclusion, attempt=attempt):
                self.run.update(conclusion=conclusion, run_attempt=attempt)
                self.complete_run(failed_jobs)
                self.command.assert_not_called()

    def test_other_conclusions_and_incomplete_runs_do_not_touch_issues(self):
        for status, conclusion in (
            ("completed", "cancelled"), ("completed", "timed_out"),
            ("in_progress", None), ("in_progress", "success"),
        ):
            with self.subTest(status=status, conclusion=conclusion):
                self.run.update(status=status, conclusion=conclusion)
                self.complete_run()
                self.command.assert_not_called()


if __name__ == "__main__":
    unittest.main()
