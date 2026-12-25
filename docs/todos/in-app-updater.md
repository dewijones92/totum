---
title: Update straight from the banner
kind: todo
status: built; tests written in part
batch: A (2026-11)
priority: high
updated: 2026-12-24
---

# Update straight from the banner

Dewi 2026-11-06 (the Pixel 4a was three releases behind). The banner's Update downloads the release APK and opens
Android's installer (REQUEST_INSTALL_PACKAGES, a FileProvider; none exist today). Obtainium keeps working beside it.

Whole-batch review: extend `Release` once with the APK asset and notes, shared with what's new.

Built 2026-11-06: see [out-of-date banner](../features/out-of-date-banner.md) and [ADR 130](../adr/0130-update-from-the-banner-and-say-whats-new.md). Checked before install: package, signing key, version. Untested on a device; tests listed in the feature doc.

## Tests written 2026-11-14

`ApkCheckTest` (every refusal of `judgeApk` and the first one wins; the APK becoming a download item). Still owed: the instrumented install of a re-signed APK, which must be refused.

## A tap fetches the newest (24 Dec 2026)

Dewi: a tap must fetch the version newest at that moment. Built with the update flow split out of `AppUpdateInstaller` so it is
tested on the JVM (`UpdateFetcherTest`, `UpdateBannerSaysTest`); see the amendment in
[ADR 130](../adr/0130-update-from-the-banner-and-say-whats-new.md). Not yet run on a phone.
