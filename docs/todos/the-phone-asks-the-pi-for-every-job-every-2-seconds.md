---
title: The phone asks the Pi for every job every 2 seconds
kind: todo
status: done 2026-12-25 (ADR 279)
area: downloads/home
updated: 2026-12-25
---

# 🏠 The phone asks the Pi for every job every 2 seconds

> **Built 2026-12-25, [ADR 279](../adr/0279-the-phone-names-the-pi-job-list-it-holds-and-is-sent-only-what-changed.md).** Off screen the phone asks every 15 seconds, and an answer carries only what changed.
> Two things differ from the outline: a running job is sent only when it changed, and the order of the list is not promised. The size below is the JSON; since 24 Dec the
> Pi compresses large answers, so the traffic was smaller. Still to read from a report: `home.jobListAnswers`, for what it saves on a real phone.

While a job runs at home the phone asks for `GET /jobs` every 2 seconds
([ADR 126](../adr/0126-a-move-to-the-pi-sends-the-file-and-every-download-says-where.md)). Each answer carries every job the Pi
holds, finished ones included: about 320 KB with some 500 downloads, so roughly 10 MB a minute for each phone, on mobile data
too. The size is an estimate from the reading that found this; nobody has measured it.

[ADR 271](../adr/0271-a-tick-a-poll-and-a-badge-read-only-what-they-use.md) made an answer cheap for the Pi to put together. It
did not make it smaller or rarer. That was left out because pull request 97 changes the polling: build this after it.

## Outline

1. **Slow down off screen.** Every 2 seconds matters only while somebody can see the progress. In the background a slower pace
   is enough, as long as "🏠 Ready at home" and auto-copy still come soon after the job ends.
2. **Leave out finished jobs that have not changed.** The Pi numbers its list; the phone sends the number it holds, and the
   answer carries running jobs, what changed since, and the ids that went. A number the Pi does not know gets the full list.
   Count a file that vanishes from the disk as a change: it changes the job without changing the stored row.
3. **Old versions keep getting full answers.** An app that sends no number gets everything, as today. An app that sends one to
   an older Pi gets a full list with no number in it, and must read that as the whole list, not as "nothing changed". Test both
   directions.
4. **Count it.** One periodic line on each side with answers, full answers and bytes, so a report shows the gain.
