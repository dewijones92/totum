---
title: DefaultDownloadManager is two lines under its size limit
kind: todo
status: open
area: downloads
priority: low
updated: 2026-12-25
---

# DefaultDownloadManager is two lines under its size limit

`DefaultDownloadManager` has 598 lines of code, counted by script, and detekt's `LargeClass` fails a class at 600. The next change to it
will not fit.

Move something out first, as a change of its own that alters no behaviour. The candidates, easiest first:

| Part | Why it can go |
|---|---|
| `measured` (the height of a finished file) | needs only `heightOf` and the item |
| `keepCaptionsInTheBackground` | needs only `captions`, `scope` and a look at the store |
| `finalFile`, `isOurMediaFile`, `leftoversOf`, `claimedPaths` | they answer "which files belong to this item"; one small class |

What starts, stops and claims a download stays together: it shares one lock.
