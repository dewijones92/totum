---
title: A group's 🔔 and the automatic Watch Later do not say that they failed
kind: todo
status: open
area: youtube
priority: low
updated: 2026-12-30
---

# A group's 🔔 and the automatic Watch Later do not say that they failed

Found on 30 December 2026 beside [the five places that now say what came of it](../features/new-content-notifications.md), and left alone there.

- **The 🔔 of a group** stays on when Android refuses the notifications of Totum. The two switches in Settings say so (`NoticeRefusal`); the page of
  a group does not.
- **The automatic save to Watch Later** when something is queued only writes a line in the log when YouTube does not take it.

**To do:** show `NoticeRefusal` under the 🔔 of a group too. Tell the failed save through `AppContainer.refusals`, once and not for each item of a
bulk add.
