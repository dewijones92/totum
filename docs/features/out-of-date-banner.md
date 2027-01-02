---
title: Out-of-date banner
kind: feature
status: built — banner shipped 2026-10-12; in-app install and What's new built 2026-11-06 (ADR 130), not yet run on a device
area: ui/diagnostics
updated: 2027-01-02
---

# Out-of-date banner

> **Since 28 Dec 2026** the banner is one line with its first button, and opens to the versions and every button. While the update comes in
> the banner is away: the progress strip shows it, with its Cancel ([ADR 312](../adr/0312-extras-fold-to-one-line-and-a-title-row-keeps-few-actions-beside-one-more-menu.md)).

When the installed build is older than the newest GitHub **stable** release (the repo's Latest; a push publishes a
prerelease canary that only becomes Latest once its tests pass, [ADR 202](../adr/0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md),
so a canary phone is never warned about a newer canary), every tab shows a red banner
above its content: **Totum is out of date**, the installed and latest versions, and **⬇️ Download and install**
with **Obtainium** (or **Release page** when Obtainium is not installed) beside it, both under the words so these get the full width. A release with no APK, or a
container with no installer (previews), keeps the old single **Update** button. Decisions and reasons:
[ADR 29](../adr/0029-an-out-of-date-build-says-so-on-every-tab.md) (the banner),
[ADR 130](../adr/0130-update-from-the-banner-and-say-whats-new.md) (installing it, and what's new).

**Not a hiding banner (2026-12-18, [ADR 255](../adr/0255-a-yellow-banner-hides-itself-after-five-seconds-and-a-red-one-stays.md)).**
The yellow status banners under it (YouTube back-off, downloads paused for room, the home server) hide themselves after 5
seconds. This one does not: it is red and carries an install action, so it stays up until the app is current.

## Seam

- `core/data/…/update/AppVersion.kt`: numeric `0.1.N` versions; anything else is not a version.
- `core/data/…/update/LatestRelease.kt`: `ReleaseSource` port (`latest`, `byTag`), `GitHubLatestRelease`, and the one
  `Release` (tag, page, publish time, `apk` address and size, `notes`) that the installer and What's new share.
- `core/data/…/update/ApkCheck.kt`: `judgeApk` (package, signing key, version) and `Release.apkDownload()`, the item
  the existing podcast fetch downloads.
- `core/data/…/update/WhatsNew.kt`: `whatsNewVerdict` (show, record only, nothing) and `whatsNewLines` (the CI
  `## What's new` section as a readable list). `NewChange.kt`: a change, the list as it is read, what is new since a version, the order.
  `WhatsNewLists.kt`: fetches the list of one version and keeps it.
- `core/data/…/update/UpdateChoice.kt`: `chooseUpdate`, the one place that decides which release a tap fetches, and why.
- `core/data/…/update/UpdateFiles.kt`: the files in `cacheDir/app-update/`: what is held, whole or part, and of which release.
- `core/data/…/update/SmallerUpdate.kt`: puts the new APK together from the installed one and what is new
  ([ADR 348](../adr/0348-an-update-fetches-only-what-is-new-in-it.md)); `ApkContents.kt` reads which file is where, `UpdatePlan.kt` decides what is
  kept. In any doubt it hands over to the podcast fetch, which fetches the whole file.
- `app/…/update/UpdateFetcher.kt`: the tap (ask GitHub, choose, fetch), what is in hand, state `UpdateInstall`;
  `UpdateDelivery` downloads and checks one release. Neither needs Android.
- `app/…/update/AppUpdateInstaller.kt`: hands a checked file to Android's installer; `UpdateNotices` for the
  notification; `WhatsNew` and `PrefsLastSeenVersion`.
- `core/data/…/update/AppUpdateCheck.kt`: the verdict (`UpdateStatus`), the 30-minute loop, and the
  report keys.
  `lookUp` says whether GitHub answered, and an answer to an older check never replaces a newer one. `watchAtTheFront`
  (from `ShellBanners`) glances at GitHub's newest tag when the app comes to the front and every 5 minutes while it is there, and asks for the release
  only when that is a new one. Without an answer to the glance it asks again when the last answer is 15 minutes old and the last question 5.
  `newerBuildSeen` checks at once when the Pi is seen on a newer build than the phone (`HomeDownloads.onNewerPi`), unless
  GitHub already named that release or a later one.
- `app/…/ui/common/UpdateBannerSays.kt`: the banner's words and buttons, from the installer's own state.
- `app/…/ui/common/PoliteBanner.kt`: `ShellBanners`, `AppShell`'s Scaffold `topBar`: this banner, the progress strip, the
  yellow banners and the device row, in that order. The first one showing pads the status bar; with none showing, `ShellBanners` is
  still as tall as the status bar, so the tab under it starts below the clock (`TheShellStaysClearOfTheStatusBarTest`).
- `app/…/ui/common/OutOfDateBanner.kt`: the banner itself;
  `app/…/ui/common/WhatsNewCard.kt`: the card, hosted by `ShellBanners`; `ChangeRow.kt`: one change, on the card and on the page;
  `app/…/ui/whatsnew/WhatsNewScreen.kt`: the page.
- Started in `TotumApplication.onCreate`; built in `DefaultAppContainer.appUpdate`.

## Update from the banner

1. **⬇️ Download and install** first asks GitHub which release is the newest ("🔎 Asking GitHub…", 8 seconds at most), then
   fetches its `totum.apk` to `cacheDir/app-update/` (resumable `.part`; Cancel keeps it), with a bar in the progress strip
   and a notification. With no answer it fetches the newest release already known and says so. If the app turns out to be
   up to date, the banner goes. An older download is finished first when at least half of what it has to fetch is here.
   Only what is new in it is fetched, when that can be done: the banner then says "⬇️ Update 0.1.N · 17 MB instead of 55 MB", and the file that is put
   together has to have the SHA-256 of the released one. A `.pieces` file is kept when the connection breaks. Without enough free space nothing is fetched.
   The installed version has to know how: 0.1.2022 is the last one that does not. So the update to the release after it still comes whole, and the first
   small one is the update from that release to the next.
2. The file is read with `getPackageArchiveInfo` and refused, deleted and explained unless it is Totum's package,
   signed, signed with the installed app's key and the release's version.
3. **📲 Install v…** opens Android's installer on a `FileProvider` URI. The first time Android has not allowed installs
   from Totum: the banner opens that setting and says so; come back and tap Install again (the file is kept).
4. If a newer release comes out while one is ready, **⬇️ Get v…** (the newest) is the main button and **📲 Install v…** (the one
   here) the second. The one here stays until the newer one is ready, also over a restart of the app. A release that
   comes out during a download does not interrupt it.
5. Old update files go when a newer one is ready and when the app is up to date.

Manifest: `REQUEST_INSTALL_PACKAGES`, a `FileProvider` (`<applicationId>.updates`, `res/xml/update_file_paths.xml`).

## What's new

After an update, once, a card **🆕 What's new in 0.1.N** tells what changed since the version this phone had before
([ADR 356](../adr/0356-what-is-new-is-told-in-plain-words-from-the-pull-requests.md)): the title of each change and how it is now, and a tap tells how
it was, why, where to find it and what to try. Each row also shows its category and major impact badge (`🆕 Feature · Major`, `🐛 Fix`,
`⚡ Improvement`, `🔧 Internal`) when present and its local merged date and time (respecting the device's 12/24h setting). The first 8 are on the card.
**🗞️ All changes** opens the page with compact filter chips (`📋 All`, `🆕 Features`, `🐛 Fixes`, `⚡ Improvements`, `⭐ Major`, hiding empty ones) and every
change by day, which is also in 🧰 Everything in Totum and behind a tap on the version at the bottom of the Library. Changes that nobody notices are one line at the end.

- The words come from `whats-new.json`, a file of the release of the installed version (`WhatsNewLists`); the last one is kept for offline.
- A release without that file, or with one the app cannot read: its notes, as before. When the file only failed to come this time, there is no card, and the next start asks again. CI lists each commit's first line there, and `whatsNewLines` renders `feat(scope): text` as `✨ Scope: text`.
- Never on a fresh install (install time equals update time with nothing stored). With neither a list nor notes the next launch tries again. An
  update in which there is nothing to notice is marked seen. The card waits while the kid lock is on.
- How the list is made: [release and performance](../how-to/release-and-performance.md).

## Logs and reports

- `[update] checked (<reason>): installed=… -> OUT OF DATE: v… is out (published …)`, or
  `up to date`, `unknown: …`, plus `[lookup failed: …]` when GitHub did not answer.
- `[update] checked (the Pi runs 0.1.N): …`, or `the Pi runs 0.1.N; not asking GitHub again, v… is already known`.
- `[update] dewidebug update tapped: known before the tap: v…; after …ms GitHub's answer: v…; on disk: …; in hand: …; fetching
  v… because …`, also kept as `update.lastTap`; `late answer to check N … ignored`; `app at the front: not checking for an
  update, …` with the reason; `v… is out while v… is downloading | ready`.
- `[update] dewidebug v…: …B of …B are new, in … requests` or `cannot come in pieces: <reason>`; `is put together: …B to fetch, …B were here`; `was put
  together and is the released file, SHA-256 …`; `is fetched whole (…B): <reason>`; `stopped with …B put together, kept`; `app at the front: the newest is still v…`.
- `[update] update tapped -> opening Obtainium | opening <release page>`.
- `[update] download: …` (fetching, already here, whole and matching, REFUSED with the reason, failed), `check:
  file=… installed=… expected=…` (the package, version and signer hashes compared), `install: …` (allow-installs
  opened, handed to Android), `tidy: …`, and `notice for v…`.
- `[whatsnew] load: installed=… lastSeen=… freshInstall=… -> verdict`, then what happened (card shown with N changes,
  recorded as seen and why, nothing fetched); `list of v…, kept | fetched: N changes, M in plain words`; `page opened: …`, `page: no list for v… (<reason>)`.
- Report state: `update.installed`, `update.status`, `update.checkedAtMs`, `update.answeredAtMs`, `update.glancedAtMs`, `update.lastProblem`,
  `update.install`, `update.lastTap`,
  `whatsNew.lastSeen`, `whatsNew.outcome`, `whatsNew.list`.

## Tests

- `AppUpdateCheckTest` (JVM): numeric ordering (0.1.99 < 0.1.100), dev builds never asking, older /
  same / newer installs, a failed lookup keeping the verdict, report keys, GitHub reply parsing, a late answer ignored, when
  coming to the front asks again.
- `UpdateChoiceTest`, `UpdateFilesTest` (JVM): which release is fetched (the half rule and its edges), and what is on disk.
- `SmallerUpdateTest` (JVM, real zip files over a real socket): only what is new is fetched and the file is the released one; a server without parts; a broken connection; a
  wrong sum; no sum or size; nothing in common; files that moved or are packed. `TheInstalledAppHelpsToMakeTheNextOneTest` (instrumented): the same with the installed app.
- `UpdateFetcherTest` (JVM): the whole tap: a stale known version, no answer, up to date, newer while ready and while
  downloading, a part finished first, a cancel, a failure with one in hand, a restart, a file that does not check out.
- `UpdateBannerSaysTest` (JVM): the banner names the installer's version in every state, and each button its own.
- `OutOfDateBannerTest` (instrumented): the banner on every tab when behind; absent when current; a newer build on the Pi
  brings it up, and its button sits under the words, downloads the APK of the release newest at the tap and checks it; the
  new states fit 320 dp (the test serves the installed app, so the check
  ends by refusing its version).
- `PiVersionBannerTest` (JVM): the Pi moving to a newer build finds the update with one request and no yellow banner.
- `ApkCheckTest` (each refusal of `judgeApk`), `WhatsNewTest` (when the card shows, its lines, `GitHubLatestRelease`) (JVM).
- `NewChangeTest` (JVM): reading the list (including optional `category`, `impact`, `mergedAt` and legacy lists without them), filter matching and counts, damaged and too long texts, skipped versions, the order. `RetryClockWordingTest` (JVM): `localDateAndTime` 12/24h and timezone formatting. `:app` `WhatsNewTest` (JVM): when the card shows, what the
  page shows offline. `WhatsNewIsToldInPlainWordsTest` (instrumented): the card, the page, category badges, filter chips, merged date/time, the kid lock, with pictures (`whats-new-categories` too).
- **Still to write**: an instrumented install of a re-signed APK, which must be refused.
