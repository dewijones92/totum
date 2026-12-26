---
title: ⏳ The wait YouTube asks for is not named everywhere
kind: todo
status: open 2026-12-25
priority: low
area: downloads
updated: 2026-12-25
---

# ⏳ The wait YouTube asks for is not named everywhere

Since 25 December 2026 ([ADR 212](../adr/0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md), amended) a
download that YouTube told to wait says so on its row, for a bot check and for a session that YouTube has rate-limited. Two places still use older words.
Read in the code, not seen on a phone.

- **The 🤖 banner** says "YouTube bot check" for a rate limit too. Both start the same back-off, which keeps only its end and not what began it.
- **The row of a download on the Pi** says that it is retrying, and why in yt-dlp's own words. `HomeDownloads` sends the phone the time of the next try and
  the reason, but not `DownloadPhase.RetryingIn.toldToWait`.

**What to do.** Let `BotBackOff` remember which of the two began it, and choose the banner's words by that. Give the Pi's planned retry a field for a wait
YouTube asked for, which an older phone ignores, and let the phone use the words it already has for its own row.
