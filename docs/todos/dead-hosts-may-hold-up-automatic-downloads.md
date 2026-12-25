---
title: Downloads from dead hosts may hold up the automatic ones
kind: todo
status: open
area: downloads
priority: low
updated: 2026-12-25
---

# Downloads from dead hosts may hold up the automatic ones

Found by reading in the bug hunt of 2026-12-25. `DeadHostsAndTheAutomaticDownloadsTest` measures it; its numbers are not read yet.

A download that fails for the network is tried again for ever, up to 30 minutes apart (`RetryPolicy`). While eight or more downloads wait
like that, `QueueAutoDownloader` starts no new one (`MAX_PARKED`). So eight hosts that are gone for good can keep the good items behind
them waiting: one gets its turn only in the moment a waiting one is being tried. A download asked for by hand is not held up.

The limit is deliberate: without it a bad connection would set the whole queue waiting. A cure has to tell a dead host from a bad
connection.

The test puts 60 good items behind none, seven and eight hosts that never answer, and behind eight that refuse at once, and prints when
they land. Next: read the numbers, then decide whether a cure is worth it. No fix before that.
