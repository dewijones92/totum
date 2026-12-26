#!/bin/bash
# One issue for the weekly run against the newest receivers: opened when there is none, else its text is brought up to date.
set -euo pipefail
title="The newest CastBay or Kodi does something the receiver matrix did not expect"
body=$(printf '%s\n\n' \
    "The weekly run of the [receiver matrix]($GITHUB_SERVER_URL/$GITHUB_REPOSITORY/blob/main/docs/features/casting.md) against the newest releases was red on $(date -u +%F): $RUN" \
    "CastBay and Kodi for Android: $ANDROID. Kodi from Ubuntu: $UBUNTU." \
    "The run's summary has the table. ❌ is something that stopped working, 🎉 a known gap that works now, so its gap can go." \
    "This text is replaced by every red weekly run.")
number=$(gh issue list -R "$GITHUB_REPOSITORY" --state open --author app/github-actions --search "in:title \"$title\"" \
    --json number -q '.[0].number // empty')
if [ -n "$number" ]; then
    gh issue edit "$number" -R "$GITHUB_REPOSITORY" --body "$body"
else
    gh issue create -R "$GITHUB_REPOSITORY" --title "$title" --body "$body"
fi
