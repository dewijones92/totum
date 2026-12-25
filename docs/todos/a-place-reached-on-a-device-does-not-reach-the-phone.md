---
title: 🎧 A podcast's place on a device does not reach the phone
kind: todo
status: open; for Dewi to decide
area: casting/pi
priority: medium
updated: 2026-12-25
---

# 🎧 A podcast's place on a device does not reach the phone

Found by reading on 25 December 2026. Not seen on a phone.

**What happens today:** an episode played for 40 minutes on a speaker or a TV, then paused or skipped there, starts on the phone at the
phone's own old place. The phone collects from the Pi *that* it was played ([ADR 224](../adr/0224-the-pi-keeps-the-play-log-and-the-phone-collects-it-into-history.md)),
not how far. A YouTube video is better off when the phone's owner is signed in: the Pi tells the account, and the phone reads it there.

**Was it chosen?** No ADR or row in `decisions.md` says so.

**What a cure would be:** the Pi's play log also holds the place reached and when, and the phone takes it over when it is newer than its
own. That needs a time beside the phone's own places, and a rule for an item finished on the device. One pull request of middle size, in
the Pi and the app.

**Why it waits:** it changes where things start on the phone, so Dewi says whether it is wanted.
