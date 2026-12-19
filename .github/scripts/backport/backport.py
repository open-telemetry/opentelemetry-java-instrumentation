#!/usr/bin/env python3
"""Verify an assisted backport before exporting or publishing its staged patch."""

import argparse
from pathlib import Path
import subprocess
import sys


def git(*args):
    return subprocess.check_output(["git", *args])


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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report", type=Path)
    parser.add_argument("--check-worktree", action="store_true")
    args = parser.parse_args()
    try:
        check_staged()
        if args.check_worktree:
            check_worktree()
        sys.stdout.write(report(args.report))
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        if isinstance(error, subprocess.CalledProcessError) and error.output:
            sys.stderr.buffer.write(error.output)
        sys.exit(f"Backport stopped: {error}")


if __name__ == "__main__":
    main()
