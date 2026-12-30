---
title: The banner can install the update, and the first launch after one says what changed
kind: adr
status: accepted
updated: 2026-12-30
---

# 130. The banner can install the update, and the first launch after one says what changed

- Status: Accepted
- Date: 2026-11-06
- Changed by: [ADR 356](0356-what-is-new-is-told-in-plain-words-from-the-pull-requests.md) (30 Dec 2026): the card tells plain words, and everything since the
  version this phone had. The list of commits stays for a release without them.

## Context

Dewi, 2026-11-06: the Pixel 4a was three releases behind. [ADR 29](0029-an-out-of-date-build-says-so-on-every-tab.md)
made a stale build loud but left the fix to Obtainium, which checks in its own time, or to a browser tab on the
release page. Two wishes followed: update from the banner itself, and after an update see what changed.

`Release` knew only the tag, the page and the publish time. The APK's address and the notes both live in the same
GitHub reply that was already being parsed, and the release body held no change list at all: it was a fixed
paragraph about installing.

## Decision

- **One extended `Release`**, read once from GitHub's reply: `apk` (the asset named `totum.apk`: address and size)
  and `notes` (the body). `ReleaseSource` gains `byTag`, which asks `releases/tags/<tag>` for the installed build's
  own notes; the default answers "unavailable", so a lambda source still works.
- **Download and install from the banner.** Update stays the banner's one button when the release has no APK or the
  container has no installer (previews). Otherwise it offers **⬇️ Download and install**, with Obtainium (or the
  release page when it is not installed) kept beside it. Since 2026-12-24
  the buttons sit under the words: beside them, a 320 dp wide screen left the words two or three letters a line.
  - The download is `HttpDownloadStrategy` (the podcast enclosure fetch) given a synthetic item, so the `.part`
    file, Range resume, the HTML-is-not-media refusal and progress are the code that already exists, not a second
    copy. It goes to `cacheDir/app-update/totum-<version>.apk`, shows in the progress strip as a task with a bar, and
    in a notification on the downloads channel. Cancelling keeps the part file; asking again resumes.
  - **Checked before Android sees it.** `PackageManager.getPackageArchiveInfo` with signing info reads the file; the
    pure `judgeApk` refuses it unless the package name is Totum's, it is signed, its signing certificates equal the
    installed app's and its version name is the release's. A refused file is deleted and the banner says why.
  - **Installed through Android's own installer**: an `ACTION_VIEW` on a `FileProvider` content URI
    (`<applicationId>.updates`, `cache-path app-update/`), with `REQUEST_INSTALL_PACKAGES` declared. A
    `PackageInstaller` session would give status callbacks but needs a receiver and a foreground hand-over for what
    Android's screen already does. The first time, Android has not allowed installs from Totum: the banner opens that
    setting, says so in one line, and the verified file waits for a second tap on **📲 Install**.
  - Old update files are removed when a newer one is ready and when the app is up to date (since 24 Dec 2026; see the
    amendment for which are kept meanwhile).
- **What's new.** `WhatsNew` compares the installed version with the last one it showed (a small preferences file).
  Different, and not a fresh install, fetches that build's notes by tag and shows **🆕 What's new in 0.1.N** once,
  as a dismissible dialog. A build with no stored version counts as an upgrade unless the package's install time
  equals its update time, so Dewi's first update after this ships still shows the card, and a fresh install never
  does. A failed fetch tries again at the next launch; a release with no list is marked seen.
- **The notes are written by CI.** The release step lists the first line of every commit since the previous release
  (GitHub's compare API, so no deeper checkout) under a `## What's new` heading, capped at 40. `whatsNewLines` reads
  only that section, drops any `Co-Authored-By`, `Claude-Session` or `Signed-off-by` line, and turns
  `feat(scope): text` into `✨ Scope: text` (🐛 fix, ⚡ perf, 🧹 refactor, 🧪 test, 📝 docs, 🔧 chore/ci/build/style,
  • for anything else). Releases made before this change have no section and show no card.
- Reports carry `update.install` (idle, asking GitHub, downloading n%, ready, refused with the reason, failed) and
  `whatsNew.lastSeen` / `whatsNew.outcome`; the log lines are tagged `update` and `whatsnew`.

## Consequences

- The card shows only the installed release's own commits. Updating across several releases lists the last one's
  changes, not the ones between.
- `REQUEST_INSTALL_PACKAGES` is a new permission. Android still asks once, in its own settings screen.
- Signing-key rotation would make the check refuse an update that Android itself would accept; this app has one key,
  kept in three places.
- The heading text lives in two places, the workflow and `WHATS_NEW_HEADING`; a mismatch shows as "no list" in
  `whatsNew.outcome`.
- Not yet run on a device or against a real CI release; the first release built from this change is the first with a
  list, and the first install through the banner is the first real test of the signature check and the permission
  screen.

## Amendment, 24 Dec 2026: a tap fetches the release that is newest at that moment

Dewi asked for this: tapping update must fetch the newest version at that moment, not just some newer one the app had
heard of earlier. The banner used the last answer the 30-minute check had, which can be hours old (a report said
"v0.1.1324 [lookup failed ...]" when newer ones had followed), its words named the newest known release while the button
installed whichever had been downloaded, and nothing checked while the phone slept. The shapes below are Claude's calls.

- **The tap asks first.** ⬇️ Download and install, ⬇️ Get and 🔁 Try again ask GitHub, with "🔎 Asking GitHub which version is
  the newest…" and Cancel on the banner, for at most **8 seconds** (a new connection on a very weak signal needs four or
  five round trips). No answer, or a failed one, fetches the newest release already known, and the banner says so. An
  answer that comes after the 8 seconds still updates what is known, but does not disturb the download. "Up to date" takes
  the banner away. It is still `releases/latest`, so never a prerelease (ADR 202).
- **One place decides:** `chooseUpdate` (`:core:data`, pure).
  - **The half rule.** An older download that is newer than the installed app is finished first when **at least half** of it
    is already here (a whole file counts), then the newest is offered. Otherwise the newest is fetched and the older part is
    dropped. Without it, a new release every 35 minutes on a weak link could throw away an 80% finished download again and
    again. What it does not promise: a link so slow that no download reaches half (about 23 MB) between two releases, *and*
    that breaks off each time, still starts again. An unbroken download is never interrupted by a release.
  - A part is known after a restart by a small note beside it (`totum-<version>.apk.json`, the release in GitHub's own
    form). If GitHub no longer has that file (404 or 410), or it is whole but fails the check, the same tap fetches the
    newest instead.
- **Newer while one is ready:** the main button is **⬇️ Get v(newest)**, and **📲 Install v(the one here)** stays second. The one
  in hand stays on the phone until the newer one is ready, so a failed or cancelled download falls back to it. It is
  also offered again, after the same check, when the app was closed in between.
- **Newer during a download:** the download finishes; a log line says so.
- **The words come from the installer's own state** (`updateBannerSays`, pure), so the version named is the one being fetched
  or installed.
- **Two checks at once do not race.** Each check has a number; an answer to an earlier check than the one already answered
  is ignored and logged.
- **Also when the app comes to the front**, if the last answer is 15 minutes old and the last question 5. With the half-hour
  timer that is at most 6 requests an hour when GitHub answers and 14 when it does not, of the 60 it allows, plus one per tap.
- Unchanged: `judgeApk`, the package, key and version checks, Android's own installer, Obtainium and the release page (of
  the newest known release).
- `AppUpdateInstaller` keeps only what needs Android; `UpdateFetcher` and `UpdateDelivery` hold the flow and are tested on
  the JVM. Reports gain `update.lastTap` (known before, GitHub's answer, how long it took, what was on disk, what was
  fetched and why) and `update.answeredAtMs`.
- Asking is shown on the banner only, not in the progress strip: it lasts at most 8 seconds and the banner is where the tap was.
