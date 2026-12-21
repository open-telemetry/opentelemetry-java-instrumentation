#!/bin/bash -e

commit=$1
if [[ ! $commit =~ ^[0-9a-f]{40}$ ]]; then
  echo "Expected a merged pull request's commit SHA" >&2
  exit 1
fi

if git -c core.hooksPath=/dev/null cherry-pick "$commit" >&2; then
  echo clean
elif [[ $(git rev-parse --verify -q CHERRY_PICK_HEAD) == "$commit" && -n $(git ls-files --unmerged) ]]; then
  if ! git diff --quiet "$commit^" "$commit" -- .github/ ||
     ! git diff --quiet HEAD -- .github/; then
    echo "Changes under .github/ require a manual backport." >&2
    exit 1
  fi
  echo conflict
else
  echo "Cherry-pick failed without merge conflicts; Copilot will not run." >&2
  exit 1
fi
