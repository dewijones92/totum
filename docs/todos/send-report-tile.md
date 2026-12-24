---
title: A Quick Settings tile sends a Totum report
kind: todo
status: built
batch: A (2026-11)
priority: medium
updated: 2026-12-24
---

# A Quick Settings tile sends a Totum report

Dewi 2026-11-06. A tile opens the diagnostics note box directly. Reuse the alarm tiles' pattern
(`DailyAlarmTileService`, `NewAlarmTileService`) and extract the note dialog from `SettingsScreen.kt:337-382`.

Built 2026-11-06: `SendReportTileService`, `SendReportActivity` (translucent), the note dialog moved to `ui/settings/DiagnosticsNoteDialog.kt`, an app-icon shortcut, and `collapseAndOpen` shared with the alarm tiles. See [crash reporting](../features/crash-reporting.md).

## Test status check (2026-12-24)

No test, on purpose: the tile only opens the note dialog, which `DiagnosticsNoteBoxTest` covers, and a tile cannot be tapped in
CI. Owed: one tap on a phone.
