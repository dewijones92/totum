---
title: Feedback on the speech boost from a phone that is not signed in
kind: todo
status: closed
area: diagnostics
priority: low
updated: 2026-12-29
---

# Feedback on the speech boost from a phone that is not signed in

"💬 Feedback" in the speech boost settings always goes the way of a report to the Pi (`ReportSubmitter`,
[ADR 190](../adr/0190-hold-the-top-right-corner-to-send-a-report-and-a-report-never-blocks-the-next.md)). A phone that is not signed in to the home server
sends no reports there ([ADR 146](../adr/0146-gpl-3-and-reports-go-to-the-pi-only-when-signed-in.md)): the feedback stays on the phone.
Every other way to report opens the GitHub form there.

Neither ADR says what this box does without a sign-in. For Dewi to choose: the GitHub form, as elsewhere, or no Feedback button.

**Closed 2026-12-29:** the settings and their Feedback box are gone, so there is nothing left to choose
([ADR 335](../adr/0335-the-speech-aware-settings-go-and-even-out-stays.md)).
