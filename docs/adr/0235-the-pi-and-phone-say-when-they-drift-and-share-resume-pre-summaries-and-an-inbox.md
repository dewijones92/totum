---
title: The Pi and the phone say when they drift, share Jellyfin resume points, pre-summarise overnight and pass items between phones
kind: adr
status: accepted
updated: 2026-12-11
---

# 235. The Pi and the phone say when they drift, share Jellyfin resume points, pre-summarise overnight and pass items between phones

- Status: Accepted
- Date: 2026-12-11
- Extends: [ADR 90](0090-a-token-per-device-and-none-in-links.md) (every home-server call goes through `HomeServerAuth`),
  [ADR 113](0113-an-ai-service-on-the-pi-and-health-the-pi-judges.md) and
  [ADR 121](0121-the-ai-service-decides-each-callers-tools.md) (the AI service and its tools-per-caller table),
  [ADR 142](0142-tl-dr-chapters-and-ask-about-this-video-are-one-transcript-digest.md) (the transcript digest),
  [ADR 154](0154-jellyfin-is-browsed-and-streamed-through-the-pi.md) (Jellyfin through the Pi),
  [ADR 228](0228-when-the-phone-and-the-pi-cannot-reach-each-other.md) (the outbox)

## Context

Wave E, pack I4, from the 8 December Fable ideas review (Dewi: *"build everything the Fables say"*). Four ideas that all live
between the phone and the Pi. Every default below is **Claude's call**, made by the builder without asking Dewi; where it
would be hard to take back it is named in the report's 🚧 section.

## 1. A banner when the Pi and the phone are more than a release apart (this change)

- **The Pi says its release.** `GET /health` carries `version` (`BuildInfo.VERSION`, the jar manifest's
  `Implementation-Version`, the same `-PversionName` CI gives the APK) and so does every job list (`HomeJobs.piVersion`),
  which the phone already reads every ten minutes (every two seconds while a job runs). The phone does not make a second
  request for it.
- **The phone judges, on the one seam the Pi's own problems already use.** `PiVersionCheck.judge` (`:core:data`, pure) returns
  a `HomeProblem` with key `pi-version`; `HomeStatus.read` adds it to the Pi's problems, so it shows on
  `HomeProblemsBanner` (the banner the Pi's YouTube back-off lines already use: `HomeHealth.youTubeBackOffs`), is told once
  as a notification when it first appears after the first read, and goes when the Pi is updated. No second banner.
- **"More than one release" is a gap of two or more in the last number of the version** on the same `major.minor`
  (`AppVersion.releasesApart`); a different `major.minor` is always apart. Either direction is flagged, with different words
  (a Pi behind says what may not work; a phone behind says to update the phone). **Claude's call:** the threshold is a constant,
  `PiVersionCheck.MAX_RELEASES_APART = 1`. Releases are numbered by CI run and a push every twenty minutes is normal, so a Pi
  that is not redeployed for an hour or two will show the banner; if that is too noisy it is one number to raise.
- **Says nothing, and says why in the log, when it cannot judge:** an older Pi that sends no version, a debug build
  (`0.1.0-dev`), a version that is not numbers. Each distinct reason is logged once
  (`Pi version check: phone=… pi=… -> banner|no banner (reason)`).
- **`tools/pi/deploy-when-idle.sh <release>`** (run by hand on the Pi; it has no timer, no cron and no service, and a test
  asserts the script holds none of them). Each pass it asks `127.0.0.1:8772/targets` whether any target is `playing` or
  `starting`, and `docker logs --since 10m totum-fetch` for lines that mean the Pi is serving something (`[home] serving`,
  `[jellyfin] stream`, any `[cast]`, `[cast-out]` or `[cast-target]` line: deliberately over-inclusive, waiting a little longer
  is the safe side). It prints each decision, waits `TOTUM_POLL_SECONDS` (60) between passes, gives up without deploying after
  `TOTUM_MAX_WAIT_MINUTES` (180, exit 3), and **treats an unreadable answer as busy, never as quiet**. When it is quiet it
  runs the documented deploy (`git pull --ff-only`, then `TOTUM_VERSION=<release> docker compose up -d --build` in
  `server/totum-fetch`), checking once more after the pull because the build takes minutes. `--check` says whether the Pi is
  quiet now and changes nothing. Test: `tools/pi/deploy_when_idle_test.py` (fake `curl`, `docker`, `git`, `sleep`), run in CI.
