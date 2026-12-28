#!/bin/bash
# The issue for the weekly run against the newest receivers.
set -euo pipefail
"$(dirname "$0")/../one-issue.sh" "The newest CastBay or Kodi does something the receiver matrix did not expect" \
    "The weekly run of the [receiver matrix]($GITHUB_SERVER_URL/$GITHUB_REPOSITORY/blob/main/docs/features/casting.md) against the newest releases was red on $(date -u +%F): $RUN" \
    "CastBay and Kodi for Android: $ANDROID. Kodi from Ubuntu: $UBUNTU." \
    "The run's summary has the table. ❌ is something that stopped working, 🎉 a known gap that works now, so its gap can go." \
    "This text is replaced by every red weekly run."
