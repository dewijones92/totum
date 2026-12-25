---
title: Downloads from dead hosts may hold up the automatic ones
kind: todo
status: open; no cure now
area: downloads
priority: low
updated: 2026-12-25
---

# Downloads from dead hosts may hold up the automatic ones

Found by reading in the bug hunt of 2026-12-25. `DeadHostsAndTheAutomaticDownloadsTest` measures it.

A download that fails for the network is tried again for ever, up to 30 minutes apart (`RetryPolicy`). While eight or more downloads wait
like that, `QueueAutoDownloader` starts no new one (`MAX_PARKED`). So eight hosts that are gone for good can keep the good items behind
them waiting: one gets its turn only in the moment a waiting one is being tried. A download asked for by hand is not held up.

The limit is deliberate: without it a bad connection would set the whole queue waiting. A cure has to tell a dead host from a bad
connection.

The test puts 60 good items behind none, seven and eight hosts that never answer, and behind eight that refuse at once, and prints when
they land. A good item takes 10 s in it, and three are fetched at once. Measured in CI on 2026-12-25, on the test's own clock:

| Dead hosts at the head of the queue | First good item | Middle one | Last of 60 |
|---|---|---|---|
| none | 10 s | 110 s | 200 s |
| 7, no answer for 20 s | 65 s | 200 s | 300 s |
| 8, no answer for 20 s | 70 s | 405 s | 3,125 s (52 minutes) |
| 8, refusing after 1 s | 12 s | 12,036 s (3 h 20) | 30,046 s (8 h 20) |

So all of them land in the end, and up to seven dead hosts cost little. With eight, hosts that refuse at once are worse than hosts that
do not answer: a good item gets its turn only while a dead one is being tried, and that moment is shorter.

**No cure now (25 December 2026).** It needs eight dead hosts at once, and none of the 12 newest reports from the phone has the line
"downloads are already waiting out a retry", so it has not been seen to happen. A cure would have to tell a dead host from a bad
connection, and a wrong guess there costs more than this does. That line in a report is the reason to look again.
