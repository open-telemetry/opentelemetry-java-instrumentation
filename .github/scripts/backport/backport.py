#!/usr/bin/env python3
"""Inspect, resolve, and prepare backports in GitHub Actions."""

import argparse
import os
from pathlib import Path
import re
import subprocess
import sys


NO_HOOKS = ("-c", "core.hooksPath=/dev/null")


def git(*args):
    return subprocess.check_output(["git", *args])


def validate_commit(commit):
    if not re.fullmatch(r"[0-9a-f]{40}", commit):
        raise ValueError("Expected a merged pull request's commit SHA")


def fetch_commit(commit):
    # A single cherry-pick needs the source commit and its parent.
    subprocess.run(["git", "fetch", "--no-tags", "--depth=2", "origin", commit], check=True)


def cherry_pick(commit):
    return subprocess.run(
        ["git", *NO_HOOKS, "cherry-pick", commit], stdout=sys.stderr, check=False
    )


def cherry_pick_head():
    return subprocess.run(
        ["git", "rev-parse", "--verify", "-q", "CHERRY_PICK_HEAD"],
        stdout=subprocess.PIPE,
        check=False,
    ).stdout.strip().decode("ascii")


def pick(commit):
    if cherry_pick(commit).returncode == 0:
        return "clean"
    if cherry_pick_head() != commit or not git("ls-files", "--unmerged"):
        raise ValueError("Cherry-pick failed without merge conflicts; Copilot will not run.")

    for revisions in ((f"{commit}^", commit), ("HEAD",)):
        if subprocess.run(
            ["git", "diff", "--quiet", *revisions, "--", ".github/"], check=False
        ).returncode:
            raise ValueError("Changes under .github/ require a manual backport.")
    return "conflict"


def merged_commit(number):
    commit = subprocess.check_output(
        [
            "gh",
            "pr",
            "view",
            number,
            "--json",
            "state,mergeCommit",
            "--jq",
            'select(.state == "MERGED") | .mergeCommit.oid // empty',
        ],
        text=True,
    ).rstrip("\n")
    if not commit:
        raise ValueError(f"Pull request #{number} has no merged commit.")
    return commit


def inspect(number):
    branch = os.environ["GITHUB_REF_NAME"]
    if os.environ["GITHUB_REF_TYPE"] != "branch" or not re.fullmatch(
        r"(?:maintenance/v[0-9]+|release/v[0-9]+\.[0-9]+)\.x", branch
    ):
        raise ValueError(
            "This workflow should only be run against maintenance/v<major>.x or release branches"
        )
    if not re.fullmatch(r"[1-9][0-9]*", number):
        raise ValueError("Enter a pull request number.")
    commit = merged_commit(number)
    validate_commit(commit)
    fetch_commit(commit)
    result = pick(commit)
    with Path(os.environ["GITHUB_OUTPUT"]).open("a", encoding="utf-8") as output:
        output.write(f"commit={commit}\nresult={result}\n")


def check_staged():
    if git("ls-files", "--unmerged"):
        raise ValueError("Unresolved conflicts remain")
    if git("diff", "--cached", "--no-renames", "--name-only", "--", ".github/"):
        raise ValueError("Changes under .github/ require a manual backport")
    raw = git("diff", "--cached", "--raw", "--no-renames", "-z")
    if not raw:
        raise ValueError("Backport would be empty")
    for metadata in raw.split(b"\0")[:-1:2]:
        if metadata.split()[1] not in {b"000000", b"100644", b"100755"}:
            raise ValueError("An assisted backport cannot introduce a symlink or submodule")
    git("diff", "--cached", "--check")


def check_worktree():
    if git("diff", "--name-only") or git("ls-files", "--others", "--exclude-standard"):
        raise ValueError("Stage all intended changes and remove untracked non-ignored files")


def report(path):
    with path.open("rb") as file:
        text = file.read(16_385)
    if len(text) > 16_384:
        raise ValueError("Backport report exceeds 16 KiB")
    status, _, details = text.decode("utf-8").partition("\n")
    if status != "READY" or not details.strip():
        raise ValueError("Copilot did not report a validated backport")
    # Indentation keeps agent text from becoming GitHub mentions, links or HTML.
    return "\n".join(f"    {line}" for line in details.strip().splitlines()) + "\n"


def resolve(commit, recreate):
    validate_commit(commit)
    if recreate:
        if pick(commit) != "conflict":
            raise ValueError("Expected to reproduce the conflict.")
        return

    work = Path(os.environ["RUNNER_TEMP"]) / "backport"
    work.mkdir()
    report_path = work / "report.txt"
    prompt = Path(__file__).with_name("prompt.txt").read_text(encoding="utf-8").rstrip("\n")
    with (work / "copilot.log").open("wb") as log:
        subprocess.run(
            [
                "timeout",
                "45m",
                "copilot",
                "-p",
                f"{prompt}\nWrite the report to {report_path}.",
                "--add-dir",
                str(work),
                "--trust-folder",
                "--no-auto-update",
                "--no-ask-user",
                "--disable-builtin-mcps",
                "--allow-all-tools",
                "--deny-tool=shell(git push)",
                "--secret-env-vars=GITHUB_TOKEN,GH_TOKEN",
                "--output-format",
                "json",
                "--stream",
                "off",
            ],
            stdout=log,
            stderr=subprocess.STDOUT,
            check=True,
        )
    if (
        git("rev-parse", "HEAD").strip().decode("ascii") != os.environ["GITHUB_SHA"]
        or cherry_pick_head() != commit
    ):
        raise ValueError("Copilot changed HEAD or ended the cherry-pick.")
    check_staged()
    check_worktree()
    report(report_path)
    with (work / "backport.patch").open("wb") as patch:
        subprocess.run(
            ["git", "diff", "--cached", "--binary", "--full-index", "--no-ext-diff", "--no-textconv"],
            stdout=patch,
            check=True,
        )


def prepare(number, commit, result):
    validate_commit(commit)
    temp = Path(os.environ["RUNNER_TEMP"])
    branch = os.environ["GITHUB_REF_NAME"]
    if result == "clean":
        fetch_commit(commit)
        cherry_pick(commit).check_returncode()
        body = f"Clean cherry-pick of #{number} to the `{branch}` branch.\n"
    else:
        work = temp / "backport"
        git("apply", "--cached", "--whitespace=nowarn", work / "backport.patch")
        check_staged()
        body = (
            f"Copilot-assisted backport of #{number} to `{branch}`. "
            "Review the adaptations, omissions, and checks before merging.\n\n"
            + report(work / "report.txt")
        )
        subprocess.run(
            [
                "git",
                *NO_HOOKS,
                "commit",
                "-m",
                f"Backport #{number}",
                "-m",
                f"(cherry picked from commit {commit})",
            ],
            check=True,
        )
    (temp / "backport-body.md").write_text(body, encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    inspect_parser = commands.add_parser("inspect")
    inspect_parser.add_argument("number")
    resolve_parser = commands.add_parser("resolve")
    resolve_parser.add_argument("commit")
    resolve_parser.add_argument("--recreate", action="store_true")
    prepare_parser = commands.add_parser("prepare")
    prepare_parser.add_argument("number")
    prepare_parser.add_argument("commit")
    prepare_parser.add_argument("result", choices=("clean", "conflict"))
    args = parser.parse_args()
    try:
        if args.command == "inspect":
            inspect(args.number)
        elif args.command == "resolve":
            resolve(args.commit, args.recreate)
        else:
            prepare(args.number, args.commit, args.result)
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        if isinstance(error, subprocess.CalledProcessError) and error.output:
            sys.stderr.buffer.write(error.output)
        sys.exit(f"Backport stopped: {error}")


if __name__ == "__main__":
    main()
