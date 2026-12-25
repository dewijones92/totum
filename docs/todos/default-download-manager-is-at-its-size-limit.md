---
title: DefaultDownloadManager is two lines under its size limit
kind: todo
status: done
area: downloads
priority: low
updated: 2026-12-25
---

# DefaultDownloadManager is two lines under its size limit

**Done 2026-12-25.** The last row of the table is now `DownloadFiles` (`:core:data`, internal, used by the manager only), moved with no
change in behaviour. The class is about 40 lines shorter. The other two rows can still go when it is full again.

`DefaultDownloadManager` had 598 lines of code, counted by script, and detekt's `LargeClass` fails a class at 600. The next change to it
will not fit.

Move something out first, as a change of its own that alters no behaviour. The candidates, easiest first:

| Part | Why it can go |
|---|---|
| `measured` (the height of a finished file) | needs only `heightOf` and the item |
| `keepCaptionsInTheBackground` | needs only `captions`, `scope` and a look at the store |
| `finalFile`, `isOurMediaFile`, `leftoversOf`, `claimedPaths` | they answer "which files belong to this item"; one small class |

What starts, stops and claims a download stays together: it shares one lock.
