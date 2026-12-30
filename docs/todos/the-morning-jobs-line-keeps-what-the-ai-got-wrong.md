---
title: The morning job's line in Settings keeps what the AI got wrong
kind: todo
status: open
area: diagnostics
priority: low
updated: 2026-12-30
---

# The morning job's line in Settings keeps what the AI got wrong

An error of the AI can quote what it was asked. Logs take only its length ([logging](../how-to/logging.md)). One place is left:
`MorningJob.detail` puts `MorningResult.picksFailed` into the last run of the job. Settings shows that line, and it is logged and part of each report.

**To do:** let the line say that "For you" failed and that the morning notification said why. The notification keeps the whole reason. It changes
a line that a person can see, so it is a decision first.
