#!/usr/bin/env python3
"""Prepare and verify Git cherry-picks without publishing credentials."""

import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys


def git(*args, check=True, capture=True):
    return subprocess.run(
        ["git", "-c", "core.hooksPath=/dev/null", *args],
        check=check,
        stdout=subprocess.PIPE if capture else sys.stderr,
    )


def oid(ref):
    return git("rev-parse", "--verify", ref).stdout.decode().strip()


def paths(*args):
    return set(filter(None, git(*args, "-z").stdout.split(b"\0")))


def unresolved():
    return paths("diff", "--name-only", "--diff-filter=U")


def pick(commit):
    if not re.fullmatch(r"[0-9a-f]{40}", commit):
        raise ValueError("Expected a merged pull request's commit SHA")
    if git("status", "--porcelain").stdout:
        raise ValueError("Cherry-pick requires a clean checkout")
    result = git("cherry-pick", commit, check=False, capture=False)
    if result.returncode == 0:
        return "clean"
    if unresolved() and oid("CHERRY_PICK_HEAD") == commit:
        return "conflict"
    raise ValueError("Cherry-pick failed without merge conflicts; Copilot will not run")


def conflict_scope(commit):
    original = paths("diff", "--no-renames", "--name-only", f"{commit}^", commit)
    current = paths("diff", "--cached", "--no-renames", "--name-only", "HEAD")
    allowed = original | current | unresolved()
    if any(path.startswith(b".github/") for path in allowed):
        raise ValueError("Changes under .github/ require a manual conflict resolution")
    return allowed


def validate_index(allowed):
    if unresolved():
        raise ValueError("Unresolved index entries remain")
    changed = paths("diff", "--cached", "--no-renames", "--name-only", "HEAD")
    if not changed:
        raise ValueError("Backport would be empty")
    if changed - allowed:
        raise ValueError(f"Unexpected changed paths: {sorted(changed - allowed)!r}")
    raw = git("diff", "--cached", "--raw", "--no-renames", "-z", "HEAD").stdout
    for metadata in raw.split(b"\0")[::2]:
        if metadata and metadata.split()[1] not in {b"000000", b"100644", b"100755"}:
            raise ValueError("An assisted backport cannot introduce a symlink or submodule")
    git("diff", "--cached", "--check", capture=False)


def render_report(path):
    with path.open("rb") as file:
        contents = file.read(16_385)
    if len(contents) > 16_384:
        raise ValueError("Backport report exceeds 16 KiB")
    report = json.loads(contents)
    if not isinstance(report, dict) or set(report) != {
        "status", "adaptations", "omissions", "validation"
    } or report["status"] != "ready":
        raise ValueError("Copilot did not report a validated backport")
    sections = []
    for key in ("adaptations", "omissions", "validation"):
        text = report[key]
        if not isinstance(text, str) or not text.strip():
            raise ValueError(f"Missing backport report section: {key}")
        # Render agent text as code, not as GitHub mentions, links or HTML.
        lines = "\n".join(f"    {line}" for line in text.strip().splitlines())
        sections.append(f"### {key.capitalize()}\n\n{lines}")
    return "\n\n".join(sections)


def assist(commit, work):
    if pick(commit) != "conflict":
        raise ValueError("Expected to reproduce the conflict")
    allowed = conflict_scope(commit)
    base = oid("HEAD")
    work.mkdir()
    (work / "original.diff").write_bytes(
        git("diff", "--binary", "--no-ext-diff", "--no-textconv", f"{commit}^", commit).stdout
    )
    (work / "allowed-paths.txt").write_text(
        "\n".join(os.fsdecode(path) for path in sorted(allowed)) + "\n", encoding="utf-8"
    )
    prompt = Path(__file__).with_name("prompt.txt").read_text(encoding="utf-8")
    prompt += f"\nRead the inputs in {work} and write your report to {work / 'report.json'}."
    with (work / "copilot.log").open("wb") as log:
        subprocess.run(
            [
                "copilot", "-p", prompt, "--add-dir", str(work), "--trust-folder",
                "--no-auto-update", "--no-ask-user", "--disable-builtin-mcps",
                "--allow-all-tools", "--deny-tool=shell(git push)",
                "--secret-env-vars=GITHUB_TOKEN,GH_TOKEN",
                "--output-format", "json", "--stream", "off",
            ],
            stdout=log, stderr=subprocess.STDOUT, check=True, timeout=45 * 60,
        )
    if oid("HEAD") != base or oid("CHERRY_PICK_HEAD") != commit:
        raise ValueError("Copilot changed HEAD or ended the cherry-pick")
    if unresolved():
        raise ValueError("Copilot left unresolved conflicts; stage each resolution")
    render_report(work / "report.json")
    git("add", "-A")
    validate_index(allowed)
    (work / "backport.patch").write_bytes(
        git("diff", "--cached", "--binary", "--full-index", "--no-ext-diff", "--no-textconv").stdout
    )


def prepare_assisted(commit, work, body, number, branch):
    if pick(commit) != "conflict":
        raise ValueError("Expected to reproduce the conflict before validating the patch")
    allowed = conflict_scope(commit)
    git("cherry-pick", "--abort")
    git("apply", "--cached", "--whitespace=nowarn", str(work / "backport.patch"))
    validate_index(allowed)
    report = render_report(work / "report.json")
    body.write_text(
        f"Copilot-assisted backport of #{number} to `{branch}`. "
        "Review the conflict resolution and the agent's validation report before merging.\n\n"
        f"{report}\n",
        encoding="utf-8",
    )
    git(
        "commit", "-m", git("show", "-s", "--format=%s", commit).stdout.decode().strip(),
        "-m", f"(cherry picked from commit {commit})",
        capture=False,
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("commit")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("pick")
    commands.add_parser("assist").add_argument("work", type=Path)
    publish = commands.add_parser("prepare-assisted")
    publish.add_argument("work", type=Path)
    publish.add_argument("body", type=Path)
    publish.add_argument("number")
    publish.add_argument("branch")
    args = parser.parse_args()
    try:
        if args.command == "pick":
            print(pick(args.commit))
        elif args.command == "assist":
            assist(args.commit, args.work.resolve())
        else:
            prepare_assisted(args.commit, args.work, args.body, args.number, args.branch)
    except (ValueError, OSError, subprocess.SubprocessError) as error:
        sys.exit(f"Backport stopped: {error}")


if __name__ == "__main__":
    main()
