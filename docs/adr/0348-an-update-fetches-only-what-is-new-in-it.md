---
title: An update fetches only what is new in it, and the rest comes from the installed app
kind: adr
status: accepted
updated: 2026-12-29
---

# 348. An update fetches only what is new in it, and the rest comes from the installed app

- Status: Accepted (29 Dec 2026; the choices are Claude's).
- Date: 2026-12-29
- Extends: [ADR 130](0130-update-from-the-banner-and-say-whats-new.md) (the banner installs the update)

## Context

An update of Totum is a file of 55 MB, several times a day, also when a few lines changed. An APK is a zip: a list at its end says which file lies where, with its
size and checksum. Compared in the real releases:

| From | To | Files that differ | To fetch | In requests |
|---|---|---|---|---|
| 0.1.1967 | 0.1.1976 | 23 of 1,455 | 23.4 of 54.8 MB | 11 |
| 0.1.1882 | 0.1.1976 | | 25.7 of 54.8 MB | 14 |

Both were put together from the older file and came out as the released one, byte for byte. Of the 23.4 MB, 14.5 are the app's code, 2.4 its texts and tables, and
6.3 the Python files. Those last ones differ in every build only because each compiled file has the time of the build in it, 4 bytes in each.

Two builds one after the other with what is decided here differ in four files, 14.5 MB, nearly all of it the code. No Python file is among them.

## Decision

- **The list first.** `contentsOf` reads the last 128 KB of the release and of the installed APK. Whatever has the same name, checksum and sizes in both is copied from
  the installed APK, which is only read. The rest is fetched by range, and less than 64 KB in a row is fetched along with what is around it: a request costs more.
- **The result has to be the released file.** Its SHA-256 is compared with the one GitHub gives with the release (`digest` of the asset), before anything else
  looks at it. After that come the checks there were: package, key, version, and Android's own.
- **In any doubt the whole file, as before**, and the log says why: no checksum, an unknown list, a server that does not send parts, a sum that is not right, more than
  90 % new, more than 40 requests, or a whole file that is nearly here already.
- **A connection that breaks is no doubt, and neither is a server that is busy** (408, 429, 5xx). The file grows from start to end, so its length says where to go on.
  The attempt ends with the reason, also when it was the very first request: whoever tapped on 23 MB is not given 55. After two attempts in a row that bring nothing
  the whole file is asked for. They count for their own release, and from the start again when the whole file brings nothing either. What was put together is thrown away only once the whole file really comes.
- **An older release is finished first when at least half of what it has to fetch has come** (the half rule of [ADR 130](0130-update-from-the-banner-and-say-whats-new.md)). What was copied
  from the installed app does not count. The steps lie in a small note beside the pieces, so their length says how much was fetched, also after the app was killed.
- **Never two halves on the disk**: a part of the whole file goes when the pieces are begun, so the room that was looked at is enough for the one that is made.
- **The banner says it**: "⬇️ Update 0.1.1976 · 17 MB instead of 55 MB". It asks for the list when the banner is on the screen, once for each release.
- **Room is looked at first.** Without enough free space nothing is fetched, and the banner says how much is missing.
- **The Python files are the same from build to build.** With `SOURCE_DATE_EPOCH` set, Python writes a sum of the source into a compiled file instead of a time. It is
  set for all of `ci.yml`, so the tests on an emulator run the same kind of files as a phone.
- **The phone's APK has no Python for x86_64** (`-PphoneOnly`, 2.2 MB). The builds for emulators keep it.
- **A new release is seen within five minutes** while Totum is on the screen. GitHub's page of the latest release does nothing but lead to the page of that release, so one
  request without a body names it. It is not one of the 60 answers an hour that GitHub gives to an address. The full answer is asked for only when it is a new one. When
  the glance gives nothing, the old way is used with its limits (ADR 130). The check every 30 minutes stays.

## Not chosen

- **Patch files made by CI**: one for each version that somebody may have, and still nothing for the version before those.
- **A `version.txt` in each release**: one more file to publish, for what the redirect says already.
- **Packing the code in the APK** (14.1 MB lies there unpacked, 7.4 packed): an update of about 9 MB, but Android has to unpack it at install, and it takes about 7 MB
  more on the phone. Not done; a decision for later.

## Consequences

- The first update to a version with this comes whole.
- Android could be asked to accept a file that Totum made itself. It does not know the difference, because there is none.
- **Totum Browser comes the same way** (ADR 334), put together from the browser's own installed file and never from Totum's. Its first install comes whole. Each app has
  its own folder, file names and memory of what was asked. The five-minute glance is Totum's alone: the browser's release is never GitHub's latest and keeps its tag, so its
  version is read from its name, with the limits of ADR 130. Nothing says "X MB instead of Y MB" for the browser.
- Totum TV and the Pi are left as they are. The same code would do for Totum TV: `SmallerUpdate` needs a release with a checksum and the path of the installed APK.
- Not tried on a real phone. The tests: `SmallerUpdateTest`, `TheInstalledAppHelpsToMakeTheNextOneTest`.
