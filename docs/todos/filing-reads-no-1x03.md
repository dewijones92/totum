---
title: Filing reads no 1x03
kind: todo
status: open
priority: low
area: filing
updated: 2026-12-30
---

# Filing reads no 1x03

On 30 December 2026 the season and episode in a name got one reader (`EpisodeCode.kt`). The filing on the Pi kept its own (`Filing.kt`),
because that one decides where files are moved. The choice is Claude's.

| Name | The one reader | Filing's own |
|---|---|---|
| `S01E02`, `s1e2` | yes | yes |
| `S01 E02`, `S01.E02`, `S01-E02` | yes (up to three signs between) | yes (one sign between) |
| `1x03` | yes | no |
| `S01E02` straight after a letter or digit, as in `ShowS01E02` | yes | yes, with two digits each |
| `S1E2` straight after a letter | yes | no |

**Why it stayed:** `ShowTidy` believes the number in a file's name before the season of its folder. If filing learned `1x03`, a file that
stands in the right folder today could move to another season at the next tidying. `PlanCheck` and `LostFilings` use the same reader.

**What it needs:** a list of the real names in the library that the two read differently, looked at by hand. Then `1x03` for new files
only, with the folder's season going first for a file that is filed already.
