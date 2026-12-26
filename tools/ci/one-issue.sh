#!/bin/bash
# one-issue.sh <title> <paragraph>...: one open issue of that title for a run by the clock: opened when there is none, else its text
# is brought up to date.
set -euo pipefail
title=$1
shift
body=$(printf '%s\n\n' "$@")
number=$(gh issue list -R "$GITHUB_REPOSITORY" --state open --author app/github-actions --search "in:title \"$title\"" \
    --json number -q '.[0].number // empty')
if [ -n "$number" ]; then
    gh issue edit "$number" -R "$GITHUB_REPOSITORY" --body "$body"
else
    gh issue create -R "$GITHUB_REPOSITORY" --title "$title" --body "$body"
fi
