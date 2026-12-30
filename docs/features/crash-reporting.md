---
title: Crash and diagnostics reporting
kind: feature
status: shipped
area: infrastructure
updated: 2026-12-30
---

# Crash reporting

A crash on Dewi's phone used to be invisible — logcat only reaches the emulator attached
to this laptop. Now every crash, and every "that behaved wrongly", arrives on his Pi with
enough context to diagnose it without asking him anything.

## The seam

One rule shapes the design: **a crash is often the last thing the process does**, so
nothing is trusted to survive it. The report is written to disk inside the crash handler
and uploaded on the *next* launch — never at crash time. A failed upload keeps the file
and retries, so a crash on the Tube still arrives later. Verified: a genuine crash whose
upload hit a DNS failure was re-sent successfully on the following launch. Since 2026-12-04 it
does not wait for a launch: a background drain sends whatever is pending as soon as there is
signal (below, ADR 206).

| Piece | Where | Job |
|---|---|---|
| `Breadcrumbs` / `Diag` | `:lib:common` | The rolling event trail, and the one call that logs *and* remembers |
| `installAndroidLogSink()` | `:app` | Routes `Diag` to logcat — the only `android.util.Log` use left |
| `CrashReporter` | `:app` | Uncaught handler; builds the report |
| `DiagnosticsStore` | `:app` | Pending reports on disk, capped at 50 reports, 40 MB and 14 days; each written under a `.partial` name and renamed into place, so nothing lists a report before it is whole |
| `DiagnosticsUploader` | `:app` | Sends pending reports at launch, on a tap, in the background and when the network returns; deletes only on success |
| `OwedStates`, `StateSource` | `:app` | Build and send the states that accepted reports still owe (out of the uploader since 2026-12-25) |
| `tools/crashlog-server` | the Pi | FastAPI sink → files + SQLite index, behind Google auth |
| `app/…/diagnostics/DiagnosticSnapshot.kt` | the app | the `state` block of every report — playback, queue, disk, settings, account, network, outbound sync — built from cached values only, so it can never hang or throw (moved out of `AppContainer` 2026-09-06; keys unchanged). A block that fails says so under its own name, `failed: ` and the kind of error, never the message; the other blocks are whole |

### Why the trail lives in `:lib:common`

It started in `:app` and that was wrong: the most valuable breadcrumbs come from the
lower layers — playback transitions, codec rejections, download failures. A trail only
the UI could write would miss exactly the lines that diagnose a bug. `:lib:common` is
pure JVM and api-exposed through `:core:domain`, so every module can feed it; a pluggable
`Diag.Sink` keeps Android out of it (silent by default, so tests and pure-JVM callers
need no setup).

## What a report contains

Verbose by explicit instruction (Dewi, 2026-07-25 — *"forget about PII or data
sensitivity … prioritise collecting data"*):

- **Identity:** app version, versionCode, **git commit** (so a report maps to code),
  build type, a stable install id.
- **The failure:** exception class, message, full stack trace, cause, thread.
- **The story:** the last 400 `Diag` events, timestamped and tagged — queue mutations,
  playback transitions, codec rejections, download start/done/failed, sync results.
- **The state at the moment it broke:** what was playing and its position, the whole
  queue, every setting, whether the network was metered.
- **Side-quest state (2026-11-06):** the `bedtime.*`, `workApps.*`, `dailyAlarms.*` and `recorder.*` blocks (the recorder's
  status, choices, whether the system taps grant is held or the taps were left on, its last result and the last start-up
  clean-up), plus `notForMe.count` and `downloads.pendingDeletes` (counts only).
- **Banners (2026-12-18, [ADR 255](../adr/0255-a-yellow-banner-hides-itself-after-five-seconds-and-a-red-one-stays.md)):**
  a yellow status banner hides itself after 5 seconds on screen, so a report cannot see it on screen. `[banner]` log lines
  say each decision (`shown`, `first on screen`, `countdown paused`, `countdown resumes`, `hidden after 5 s on screen`,
  `shown again: a new problem`, `kept hidden: no new problem`, `kept hidden: same problem, new wording`, `kept: broken`,
  `gone`) with the banner's tag, `problems=` (which problems it shows), `broken=`, `covered=` (`no`, `player-or-page`,
  `app-in-background`) on the shown, hidden, paused and resumed lines, title and lines, and the `vitals` block keeps
  `banner.<tag>` (`banner.polite-banner`, `banner.download-room-banner`, `banner.home-problems-banner`: the latest state
  in words, with the time, "not yet seen" while it appeared covered, kept through a rewording) plus the counters
  `banner.warningsShown`, `banner.warningsRestarted`, `banner.warningsHiddenAfterTimeout`, `banner.brokenShown` and
  `banner.rewordings`, so a report whose log ring has rotated still says whether a warning was seen and had hidden. A
  rewording is logged on the first and every 20th since the banner showed.
- **The device:** model, Android version, ABIs, heap and system memory, free storage.
- **Up to ~400KB of logcat** — where the Media3 / MediaCodec lines live, which is what
  actually diagnosed this project's playback bugs. An app can read only its OWN log, so an
  idle session is nearer 20KB. It is **bounded at 3 seconds**, and a report that hit the
  bound says so in the field itself: `logcat unavailable: it did not answer in 3s`. The bound
  is on the DRAIN rather than on the process exiting, because this runs from the
  uncaught-exception handler one line before the report is written — a `logcat` that never
  returns would mean no report at all, and a wedged `logd` is exactly the device duress that
  correlates with crashes worth having. `drainWithin` holds it; `BoundedDrainTest` covers it.

**Sending never blocks the app, and never floods the sink.** The upload runs on the transfer
HTTP client rather than the shared one, so asking for a report does not light the global busy
bar, and the Settings button says "saved — it will send" because that is what happens: the
report is written to disk and uploaded on the next opportunity. Nothing uploads from a test
run at all — see "What is NOT sent" below.

**One security exception, which is not a privacy preference:** the YouTube OAuth tokens
are never read into a report. A token in a transmitted log is an account-takeover risk
rather than a disclosure of viewing habits.

**The one redactor goes over every report as it is sent (2026-12-24, [ADR 159](../adr/0159-a-crash-screen-and-a-state-dump-for-every-report.md)).**
`ReportCleaner` keeps every field and takes keys, sign-ins, email addresses, network addresses and the query of an address
out of the text. Titles, ids and paths stay. The log line `value(s) redacted on the way out` counts them.
A value the redactor fails on reads "⚠️ left out: it could not be checked", and the report still goes.

## Screenshots (2026-10-15)

Dewi asked to attach screenshots, several, when sending diagnostics. The note dialog has **📎 Add screenshots**,
which opens Android's photo picker (no permission needed, up to 6 images). Each picked image is encoded straight
away (longest side 1600 px, JPEG quality 80, or 60 if still over 450 KB), so Send still writes the report at
once. The screenshots go into the report JSON as `screenshots`: name, mime, width, height, bytes, base64. That
keeps a report well under the 8 MB that nginx and the server allow; a phone screenshot came out at 34–57 KB.
The server stores the body as-is. To look at them:
`python3 tools/crashlog-server/screenshots.py <report.json> [out-dir]` (with no folder, a private one outside any repo).

Verified on `totum-api35` through the real picker: two images attached, uploaded (202), extracted from the
server's copy and readable. Tests: `ScreenshotSizingTest`.

## Reading them

```bash
curl -s https://crashlog.333133333.xyz/latest              # newest report, pretty-printed
ssh pi@333133333.xyz 'cat /home/pi/crashlog-data/reports/*/*.json'   # works even if the service is down
```

The web index (`/`) filters by commit and exception and groups by exception; `/api/reports`
is the machine-readable list. Reports are stored as plain files first and indexed second,
so an unparseable payload is still kept and still visible.

## An emulator writes reports but does not send them (2026-09-20)

Every instrumented run launches the app, and the app uploads whatever is pending — so the sink
filled with test output. Counted on the Pi:

```
September 2026:  106 reports total
                 100 from an emulator
                   6 from Dewi's phone
```

That is the **"26 unread reports" failure this feature's own triage half was built to prevent**,
recreated at a much higher rate, and it buries the reports that are somebody actually saying
something: the one real report of 20 September — the rewind bug — sat among forty test uploads
made the same morning.

**The discriminator is instrumentation, not the device**, and getting that wrong cost a whole
round. The first version guarded only the automatic launch-time upload and achieved close to
nothing: the tests producing the noise are **hand-sends by construction** —
`DiagnosticsContentTest` and `DiagnosticsNoteBoxTest` call `sendDiagnostics()`, the same seam the
Settings button calls, and neither is excluded from the ordinary CI job. No `Build` heuristic can
separate those from a person, because on the device they are identical. Whether a test runner is
in the process separates them exactly, and `androidx.test` is an `androidTestImplementation`
dependency that never ships.

A person tapping "Send diagnostics" on an emulator still sends — that is where this app gets
debugged, and a button that silently did nothing while the UI said "Sent" would be worse than the
noise it avoided. Reports are still written in every case, and read off the device with `adb`.

The emulator check remains as a **secondary** guard on the automatic path, for an emulator someone
is driving by hand. Its false-positive cost is bounded by the same rule: a misdetected phone still
gets its report out the moment the button is tapped.

### The detector leads with `Build.HARDWARE`, because it is the only stable signal

Measured on the running AVD with `adb getprop`, not assumed:

| property | value |
|---|---|
| `FINGERPRINT` | `google/sdk_gphone64_x86_64/emu64xa:15/…` |
| `PRODUCT` / `MODEL` | `sdk_gphone64_x86_64` |
| `HARDWARE` | **`ranchu`** |
| `DEVICE` | **`emu64xa`** |

So the obvious `FINGERPRINT.contains("emulator")` does **not** fire — it says `emu64xa` — and the
clauses that do fire depend on a naming convention Google has already changed twice
(`sdk_phone_armv7` → `sdk_google_phone_x86` → `sdk_gphone64_x86_64`). `ranchu` (and the older
`goldfish`) is the QEMU machine type every AOSP, Google-APIs, ATD and Play-Store image reports,
across API levels, and it is what CI's image reports too.

`EmulatorsDoNotUploadTest` guards all four behaviours, each proven to fail on its own mutation.
Two of its cases exist because of mistakes made writing it: one version **could not fail at all**
(it matched `"uploading"`, a substring of `"not uploading"`), and the case that matters most —
a hand-send from a test being suppressed — was missing entirely from the version that shipped the
ineffective guard.

## Not just crashes

Most of this project's bugs weren't crashes — they were wrong behaviour. **Settings →
Diagnostics → "Send diagnostics"** sends the same report with no crash involved, which is
how a "this played the audio-only file as a video" report gets diagnosed.

## A frozen main thread says where it was (2026-10-30)

Report 0.1.762 had a two-second freeze after every queue change, and nothing in it said what the
main thread was doing: a report carried no frame timing at all, so the freeze showed only as a gap
between log lines. `MainThreadWatch` now pings the main thread every 100 ms while a Totum screen is
started (it waits, costing nothing, while none is). When a ping is late it samples the main thread's
stack every 100 ms until the ping runs, and a stall of about 400 ms or more (400–500 ms, since a
stall can begin up to a tick before the ping it delays) becomes one `[main]` warning: how long, how
many samples, and the three places it was seen most. A place is the top frame, then up to ten frames
below it that are not the platform's, then up to three of Totum's own (`com.dewijones92.`, in a debug
build), each printed as `at class.method(File:line)` and joined by ` < `. Stalls within 10 s of a
logged one are counted into the next line; the vitals carry `main.stalls`, `main.worstStallMs`,
`main.lastStall` and `main.worstStall` (the worst one's places, logged or not).

In a release build every app and library frame is an R8 name (`c55.a`), so read a line by retracing
it with the `totum-mapping.txt` shipped beside that release's APK:

```bash
grep -o 'the main thread stalled.*' report.txt | sed 's/ < /\n/g; s/; [0-9]*× /\n/g; s/ it was [0-9]*× /\n/' > stalls.txt
~/code/android-sdk/cmdline-tools/latest/bin/retrace totum-mapping.txt stalls.txt
```

On the swiftshader emulator, long frames waiting on the render thread (`postAndWait`) show up as
stalls too: they are real waits, but the emulator's, not the app's. See ADR 100.

## Who asked for a seek (2026-10-31)

Report 0.1.766 showed a film jump from 31:31 to 0 with nothing to say why. Now every seek-type
command reaching the media session is logged as `[seek] <what> asked by <the app | the notification
or lock screen | a package>` (`onPlayerCommandRequest`, `SessionSeeks`), and the app's own
`seekTo` adds `the app seeks to Nms [at <calling frame>]`. The vital `main.watch` says the stall
watch is alive even when nothing stalled. See ADR 103.

**Which control asked, and how (2026-12-17, report 20261213T181955).** The calling frame named
`PhonePlayerActions.seekTo` and nothing more: the seek bar, the chapter list, a time link and the digest all reach it,
and the seek bar logged nothing, so "why did it go back to the start" could not be answered. Every seek to a place the
player screen asks for now goes through one seam (the skip buttons, ⏪ 10 s and ⏩ 30 s, do not: they are relative seeks,
`PhonePlayerActions.seekBackward`/`seekForward` on the phone and `TargetPlayerActions.seekBy` on a target, and stay
outside it, ADR 249), `SeekAsk(source, toMs, detail)` (`ui/player/SeekAsk.kt`), turned into
`(SeekAsk) -> Unit` by `rememberSeekAsks` and logged once under `[seek]` as `dewidebug <source in words> asked for a seek
from <ms> to <ms> (<jump>): <detail>`. The sources: the seek bar, the chapter list, a chapter of the transcript digest,
a moment in an Ask answer, a time link in the description, a transcript line (each a string literal, so R8 cannot rename
it). The seek bar's detail says whether it was a tap or a drag (`seekGesture`: at most 3 value changes and a movement of at
most a hundredth of the length after the first touch is a tap), where the first touch landed and how far that was from the
thumb (the "first touch" is the first value the slider reports, which for a drag is where the finger was when the drag
began, not where it went down; so a drag delivered as a single move, as an instrumented test's lone `moveTo` is, reports
one change where it ended and is said as a tap; a finger normally sends several moves, so on a phone only a flick that
arrives as one move would be misnamed, and the values alone cannot tell it from a tap), how far and how long it moved, and whether the bar was over the video or under the artwork, the video controls were
shown, the player was full screen and the phone was in landscape. A `controlsShown=false` on a seek-bar line means the
bar was still being dragged when its controls began to hide: since [ADR 249](../adr/0249-a-tap-while-the-video-controls-fade-out-shows-them-and-never-reaches-a-control.md)
a touch that goes down during the fade-out never reaches the bar (the down shows the controls again, logged under
`[player]`),
so any other `controlsShown=false` line means that gate let a touch through. The digest's own `chapter tapped` and `answer moment tapped` lines and the transcript's
`line tapped` moved into the seam's detail. Not through the seam: a moment opened from a notification or the Moments list
(`MomentActions.play`, which logs its own line with where it came from) and the restart-to-0 of Previous
(`PlaybackQueue`); both still get the `the app seeks to` line with its calling frame.

## Every pause says why, and a flight recorder (2026-11-06)

Code first for Batch A; tests follow in the testing stretch. Decision and limits: ADR 120.

- **Pauses.** `[playback]` lines now read `PAUSE wanted — reason: …` (Media3's reason in words: a
  play/pause request, audio focus lost, audio becoming noisy, a remote controller, end of item, suppressed
  too long) and `playback suppression is now: …`; the `paused` line repeats the last request. The session
  logs `play or pause asked by <the app | the notification or lock screen | a package>`, and an in-app pause
  logs `pause requested by the app via toggle|setPlaying(false), from <three frames>`. Vitals:
  `playback.pauseRequests`, `playback.playRequests`, `playback.lastPlayWhenReadyChange`,
  `playback.lastSuppression`.
- **Casting.** `[cast] session starting | resuming | SUSPENDED | ending | ENDED | START FAILED | RESUME
  FAILED on <device>` with the code through `CastCodes` (named when the SDK names it, else `N unknown code`).
- **The longer lane.** Lines tagged `Exsurge`, `DailyAlarm`, `reminders`, `cast`, `home`, `ask` and
  `speakers` live 12 hours (max 1,000 lines) in `Breadcrumbs`, apart from the 30-minute playback lane;
  `events` in a report merges both in time order. **Each tag has a share of the 1,000** (11 Dec 2026, ADR 238): a tag over its
  share (1,000 divided by the tags present) loses its own oldest lines first, so one chatty tag can no longer push the rest out
  (in 9 of 14 field dumps the ring was at its cap, `advance` alone 13-52% of it, one "12-hour" ring spanning 110 minutes).
  When anything was dropped the first event of a report is `[log-ring] kept log ring: N line(s) were dropped ..., by tag:
  advance=..., download=...` (counts since the app started; never carried across a restart). The player's
  "up next: N of M will be skipped" is now logged when its counts change, not on every play-state change.
- **Flight recorder.** A stall give-up, a cast session drop, or an Exsurge summons outside active hours
  writes the trail to `files/flight-recorder/<epoch>-<kind>.json` (newest five, seven days, 200,000
  characters each, one per kind per two minutes). Every report carries them as `flightRecorder` (at most
  1,000,000 characters). Find a trigger in the trail as `flight recorder: saving the trail (<kind>) because
  <detail>`.
- **Repeat.** The state block has `playback.repeatNow` (effective, kid lock included) and
  `settings.repeatMode` (stored).

## Send a report from a tile or the app icon (2026-11-06)

A Quick Settings tile **🐞 Send Totum report** and a long-press app-icon shortcut **🐞 Send report** open the same
"What went wrong?" box as Settings, over whatever is on screen: a small translucent activity
(`SendReportActivity`, whose one window holds the box, ADR 135) hosting `DiagnosticsNoteDialog`, which was moved out of `SettingsScreen` so both use one
dialog, screenshots picker included. Sending saves the report through `container.sendDiagnostics`, shows a task in
the progress strip while it is written, and a toast says it is saved and will send. An empty note is still sent,
with the fallback "Sent from the Quick Settings tile" or "Sent from the app-icon shortcut", so triage can tell the
routes apart. The tile opens the box through `collapseAndOpen`, the helper the alarm tiles now share. Android shows
about four shortcuts per launcher, counting the dynamic pinned and recent ones, so the report shortcut may sit under
the fold. Log lines: `[diagnostics] report box opened from the … `, `… dismissed without sending`, `report from the …:
sending N chars and M screenshot(s)`, `… is saved on the phone`.

## Who it goes to (2026-11-07)

Only a phone signed in to a home server sends reports to the Pi (with its device token as `X-Totum-Token`); any other
phone keeps them and offers "🐙 Report on GitHub" instead. See [licence-and-reports](licence-and-reports.md) and
[ADR 146](../adr/0146-gpl-3-and-reports-go-to-the-pi-only-when-signed-in.md).

## A crash screen, an optional Pi, and the state with every report (2026-11-13)

[ADR 159](../adr/0159-a-crash-screen-and-a-state-dump-for-every-report.md). The handler also writes `files/last-crash.json`
(`CrashRecords`); the next cold start opens `CrashActivity`: "❌ Totum crashed", the stack trace, 🐙 Report on GitHub (ADR 146's
preview, with the whole trace in the copied body), 📋 Copy, 🏠 Send to my Pi (signed in only) and Continue. Settings → Diagnostics
gains "🏠 Send diagnostics and crash reports to my home server" (default on; off means the launch-time upload posts nothing and the
report row offers GitHub) and "📤 Send my state to Claude" (signed in only).

A crash or diagnostics report that the Pi accepts is followed by one gzipped **state dump** (`StateDump` in `:core:data`: the
backup with the live queue, the Ask snapshot, every SharedPreferences file but the credential ones, all through the one
redactor) to `POST /ingest/state`. `tools/emulator/load-state.sh` restores one into `totum-api35` through the debug-only
`StateDebugReceiver`; the same receiver has `DEBUG_CRASH` (shows the crash screen) and `DEBUG_DUMP_STATE`.

### The state belongs to its report (2026-11-14)

The dump is posted with the report's id (`X-Totum-Report-Id`, the id the sink returned) and the crashlog server keeps it
**for as long as that report is unconsidered**, deleting it the moment the report has a verdict (the ✅ in
`tools/crashlog-server/triage.sh considered`, which marks a report that still has its dump with 📦). Fetch one with
`triage.sh show <report id>` (the note, key facts, the screenshots saved to a folder, and where the dump is; `considered` also shows 📷 N screenshots and 📝 when the reporter wrote a note), `triage.sh state <report id>` (saved as `<report id>.json.gz`, mode 600, in `${TOTUM_STATE_DIR:-$HOME/state-dumps}`, a mode 700 folder outside every repo, with the path printed; `*.json.gz` is also in the root `.gitignore`, because a dump is personal and the repo is public, hard stop 5) or load it into the emulator with `tools/emulator/load-state.sh <report id>`. A safety cap
(`CRASHLOG_MAX_UNCONSIDERED_STATE_MB`, 1024) refuses a new one with a `507`, which the phone keeps and tries again (24 Dec 2026; before, the oldest was dropped). A dump with no report id
(an older phone, or "📤 Send my state to Claude" on its own) is still kept apart, newest five.

### A fresh state dump on demand, before every big batch (2026-11-20)

A Quick Settings tile **📦 Send my state** (`SendStateTileService`) sends one state dump to the Pi now, through the same
path as Settings → "📤 Send my state to Claude": both call `AppContainer.sendMyState` (`diagnostics/SendMyState.kt`), which
runs `HomeReports.sendState` as a tracked task in the progress strip and turns the `StateSend` outcome into one message
(`StateSend.message`), so the two cannot word a result differently. The tile shows ⏳ while it sends, ignores a second tap
until it is done, and ends with a toast and its subtitle: "✅ State sent to your Pi (N KB)", or, when the phone is not signed
in to the home server, "⚠️ Not signed in to your home server, so nothing was sent." Log lines (`diagnostics`): `dewidebug send
my state asked for from <where>` and `… from <where> ended: <outcome>`. `tools/state/pull-state.sh` then copies the Pi's newest
dump (read-only ssh) into `~/claude-tasks/state-dumps/` with mode 600 and prints its file name, app version, when it was taken
and its age, warning on stderr when it is older than 3 days (`STATE_MAX_AGE_DAYS`), and skipping dumps from debug builds (`0.1.0-dev`, the emulator); it never prints anything from inside the dump.
ADR 159's amendment of 2026-11-20 records the decision.

`triage.sh considered` with no date lists every unconsidered report whatever its age plus the last 7 days of considered ones, and its footer always gives the server-wide unconsidered count with a `🚨` line when a date window hides one (2026-11-20: a 7-day default had hidden five reports from 14 October for five weeks).

On the phone, the report and its state stay pending together: once the sink accepts the report the phone keeps it with a
`.receipt` (the id and the number of state attempts) until the state is accepted. A failed state is retried at the next
upload run, sending only the state, never the report again, up to five attempts; a refusal a retry cannot fix (HTTP 4xx, 413
included) or a dump over 31 MB is not retried. Every outcome is a `diagnostics` line with the report id and the HTTP code
(`state for report <id> failed (HTTP 503); kept pending …`, `… refused with HTTP 413 (state too large), not retried`,
`giving up on the state for report <id> after 5 attempts …`, `state too large, N bytes against the limit …, not sent`).
[ADR 159](../adr/0159-a-crash-screen-and-a-state-dump-for-every-report.md)'s amendment has the rules and the deploy order.

## A note on log volume

The silence detector enters silence every few seconds during speech. Logging each one
flooded the trail and evicted the useful lines, so it logs the first plus every 50th with
a running count — enough to prove detection works, quiet enough to leave room for signal.

The skip-silence speed change had the same problem and was worse: **239 lines, 59% of one
400-entry report**, leaving sixteen minutes of history in a buffer meant to hold hours —
precisely when a stall needed explaining. Same treatment: counted, every 50th logged.

That is the one real constraint on the "log generously" rule in `CLAUDE.md`. Anything firing
many times a second gets counted and logged periodically. Counted, never silent.

## Log the decision, not just the outcome (2026-07-28)

Dewi asked whether the playback position clears when switching bottom tabs. The honest
answer was that the diagnostics *could not say* — nothing recorded that a tab had been
switched — so the question was unanswerable rather than answered. His standing instruction
came from that and now governs this repo: err on the side of far more logging, because an
unlogged decision is an unanswerable question.

Four trails were added, each closing a specific blind spot:

| Trail | Answers |
|---|---|
| `nav` | which tab, when — the correlation everything else needs |
| `place` | where a screen was on entry and exit; if they differ, state was lost |
| `vm` | whether a view model was recreated (it is not — ruled out a whole class of cause) |
| `advance` | which of four reasons stopped an auto-advance |
| `queue` | *which operation* mutated the queue, not just the resulting snapshot |

The queue one is the subtle one. A cursor of `-1` is what **both** a deliberate "peek" and a
hydration-with-nothing-playing look like, and telling those apart decides whether an
auto-advance failure is a bug or by design. It was impossible to tell from a report; every
mutation now carries one word of intent.

`place` has a trap worth knowing: `entered` appears *before* the previous screen's `left`,
because `AnimatedContent` composes the incoming destination before disposing the outgoing
one. Not a bug, but it reads like one.

**This paid for itself the same day, twice.** One `nav` line found a root cause on the very
next report: an `extract` completed, the user switched tab 1.7s later, and nothing ever
played — because row actions ran playback on `rememberCoroutineScope()`, which dies with the
composition.

Then the `advance` trail answered "it didn't auto play next in my pocket" outright (the
setting was off) *and* exposed a second bug in the same report: the decision was not reached
until seven minutes after the item ended, when the app returned to the foreground. Snapshots
kept arriving throughout — so the contrast between the two trails is what localised it. A
lone trail says what happened; two trails disagreeing say *where*.

## A report that waits says why, and its state is streamed (2026-12-11)

Report `20261210T070542-1431a264`: on good Wi-Fi the phone said a report was "waiting for good signal". The real cause, at
07:03:30, was `state not sent: the dump could not be gathered - java.lang.OutOfMemoryError: Failed to allocate a 41029184 byte
allocation ... growth limit 268435456`, retried three times in two minutes with the same result. The queue had about 6,800
items, and `StateDump.build` wrote `json.toString()` and then `toByteArray()`: two copies of a 20-40 MB document, each a single
contiguous allocation, before gzip made it 1.6 MB.

- **Streamed** (`StateDump` replaced by a row at a time on 2026-12-24, below). `StateDump.writeJson` writes the tree through `Json.encodeToStream` into the `GZIPOutputStream`
  (`StateDump.packJson`), and `AskStateWire.pack` does the same, so the document never exists as one string or byte array. The
  Ask log line no longer builds a string only to print its length. Not streamed: the scrub (`StateScrub.clean`) still copies the
  tree, and `BackupCodec.encode` still makes the queue's pretty-printed text once (a few MB); both are many small objects or a
  string a fraction of the old one, not a 41 MB block. **Peak heap was not measured on a phone**; the test pins the shape
  (no single write over 1 MiB for a 14 MB document) rather than the number.
- **Why it waits is a `WaitReason`:** `NO_NETWORK`, `OUT_OF_MEMORY`, `STATE_NOT_GATHERED`, `PI_NO_REPLY`, `PI_ERROR`. The
  uploader records it where the failure happens (`uploadFresh`, `tryState`/`retryState`, the no-network branch), carries it on
  `UploadOutcome.why`, `ReportFate.WillRetry.why` and `WaitingReports.why`, and logs `dewidebug <trigger>: N report(s) still
  waiting because <reason>`. (Since ADR 269 the words come from `ReportStatus`, below, and reasons about details are kept apart.)
  The toast, the Settings row, the Settings reason line and the crash screen used one mapping
  (`WaitReason?.waitingText()`); only `NO_NETWORK` says "signal". With no reason recorded the text is "it will try again by
  itself". "Sending by itself is off" is unchanged and does not claim a reason. The `retry queued` log line no longer says
  "once there is signal"; it names the reason.
- Tests: `StateDumpTest` (the 14 MB write seen red at one 14,397,791-byte write, and the streamed dump unpacking to the same
  JSON), `DiagnosticsUploaderTest` (OOM, other gather failure, no reply, HTTP 503, no network; five seen red) and
  `ReportWordingTest` (one wording per reason, seen red).

## Tests

`lib/common/src/test/kotlin/.../DiagTest.kt` — breadcrumb recording, sink routing, warn
formatting, oldest-first ordering, and buffer eviction at the cap.

Verified on-device end to end: forced crash → 154KB report on disk → DNS failure kept it
→ next launch uploaded it → indexed on the Pi with a 9-event trail, stack, and state.

## From a trail to a timeline (2026-07-27)

Dewi's ask: press a button and send "the last 30 mins of logs/analytics", including what
is downloading or streaming.

**The trail is time-bounded now, not count-bounded.** Nothing younger than 30 minutes is
dropped; at least 400 entries are kept regardless of age, so a quiet session still has
context; and 5,000 is a hard ceiling on memory. An entry is evicted only when it is
*both* past the floor and past the window — so age protects a line the count would have
evicted, and vice versa. A chatty minute of ticks can no longer push out the thing that
broke twenty minutes ago.

**`ActivitySnapshotter` writes a line every 30s** naming what is playing and where, how
long the queue is, and every download in flight with its progress. Transitions alone
answer "what happened" but never "what was it in the middle of" — a download stuck at 40%
for ten minutes produces no events at all, which is exactly when it matters. Silent when
nothing is happening, so an idle app spends none of the window.

**More paths instrumented:** subscribe / unsubscribe (with failures and unparseable
feeds), and every settings change, routed through one logged path so a report can say
*when* a setting changed rather than only its current value.

Verified on device: `[snapshot] playing "…" at 29346ms (running); queue=5; downloading=0`.

## Autoplay to the next item is traceable end to end (2026-07-31)

Dewi asked whether the advance is properly tracked. It was, for the *decision* — every refusal
already said why — but three things were missing, and each was a case where a report could not
answer an obvious question. All three verified on the emulator with the screen off:

```
[playback] ended at 18940ms of 18933ms — jNQXAC9IVRw "Me at the zoo"
[queue]    advanced from index 10 to 11 of 20 — "Learning C++ at 18 years old"
[advance]  jNQXAC9IVRw ended -> queue advance=true
[playback] playing at 608094ms — 3436ms of silence since the last item ended (SLOW handover)
```

- **The success now names where it went.** Only the refusals spoke, so an advance onto the wrong
  item read as `advance=true` with no clue which of sixty entries it landed on.
- **A skipped entry says which one and that it would not play.** `nothing playable after index 3`
  with a full queue previously named none of the items it had refused.
- **The handover is TIMED in wall clock.** The one number that says whether autoplay felt right,
  and the one number nowhere in a report: `ended` and `playing` both carry media positions, so a
  3-second handover and a 40-second one were indistinguishable. Now measured, flagged past 3s,
  and counted in Vitals as `playback.handovers` / `playback.handoverMs`.

The 3436ms above is itself the explanation working: that item was part-watched, so it took the
extraction path rather than SABR, and extraction costs seconds. The log now says so instead of
leaving a gap to wonder about.

## Checking for new content on demand (2026-08-01)

The six-hourly `NewContentWorker` was the least observable thing in the app: it runs in the
background, said nothing at all, and swallowed any exception into a bare `Result.retry()`. "I
never get notified about new episodes" could not be investigated without waiting a quarter of a
day per attempt.

**Settings → Check for new content now** runs it by hand and says what it found. Worker and
button call the same `NewContentCheck` — a button running *nearly* the same code is worse than
no button, because it would prove the wrong thing.

Its four outcomes exist because they mean different things to a person: nothing new is success,
undelivered almost always means notification permission was never granted (something you can
just fix once told), and a throw is a bug. They were a boolean and a discarded exception, which
is precisely how "I never get notified" and "there was nothing new" became indistinguishable.

Verified on device:

```
[podcast] refreshed 1 feed(s): 1 updated, 0 failed
[content] checked 2 source(s) (0 failed): 1 with items, 0 new across 0 source(s)
[content] nothing new; seen-state advanced
```

with "Nothing new since the last check." shown on the row itself.

## The pillar was lying, and the sync said nothing (2026-08-11)

Dewi asked whether every YouTube interaction reaches his account, so the algorithm learns from what
he actually listens to. It did not, and the diagnostics both proved it and explain why it took so
long to notice.

`PlaybackQueue.route()` handed the player `MediaKind.PODCAST` for its two audio routes — meaning
"play this as audio", not "this is a podcast" — and `WatchHistorySync` skips anything that is not a
video. So a YouTube video played from a downloaded file was never reported. Report 0.1.376: four
plays in three minutes, and only the streamed one reached YouTube. `playing.kind = PODCAST` for a
YouTube video is the whole diagnosis, sitting in the state block.

**Both early exits were silent `return`s.** That is why weeks passed: the app decided not to tell
YouTube about most of the listening, and no line anywhere said so. They now say which item and why,
once per item rather than per emission — the state stream ticks twice a second and a live stream
never learns its duration, which would be a flood.

Two further lessons worth keeping:

- **A session was opened in one place and needed in another.** `beginSession` was called only by
  the launcher's streaming path, so a queue item played from disk had none and every ping would have
  come back `NoSession` even after the pillar was fixed. It is now ensured where the reporting
  happens, which no caller can forget.
- **The scope of a claim needs checking against the code, not inferred from the shape of the bug.**
  My first account of this said Listen-mode streaming was affected too. It was not: that path goes
  through the launcher, which lets `kind` default to VIDEO. Writing the test is what found the
  correction, before it reached a commit message.

### Searches are attributed too, safely (2026-08-11)

Dewi: *"authed requests every if sensibly possible"*. Video search was anonymous, so none of it
reached his account — and search history is a real algorithm input.

A signed-in attempt now runs first, as the **TV client**, because that is the only identity
InnerTube serves a bearer token to (a bearer with an ANDROID or WEB context is answered `HTTP 400`,
the same lesson `playerDowngradedTv` already carries).

**It can only ever add.** An authed attempt that fails *or parses to nothing* is discarded and the
anonymous search runs instead. That second half is the important one: nobody can know from here
whether the TV client answers `/search` with renderers this parser understands, and "no results" is
not an error — so without that rule a wrong guess would silently empty the search screen, which
looks exactly like YouTube having nothing for you. Which path answered is **logged**, so the next
report from his phone settles it instead of another guess.

**It works, and that was measured rather than hoped.** The first version parsed only the classic
`videoRenderer` and fell back every time — seen on the emulator as `signed-in search parsed to
nothing`. Probing the endpoint with a real token showed the TV client answers with
`lockupViewModel` tiles instead, which **this repo already parses for the channel tabs**, so the
authed path reuses `LockupParser` rather than growing a third search parser. On device now:

```
[search] searched as the account — 8 result(s), so it counts towards history
[search] next page -> 8 returned, 16 total (more=true)
```

Paging is attributed too.

### One place attaches the token (2026-08-11)

Dewi: *"make sure we have as much as possible auth requests to YouTube. Maybe some global
middleware"*. Every InnerTube request already passes through one `execute`, so the rule lives there,
keyed on an `Identity` the call site names: **the token goes on every request whose declared client
will accept one, and on no others.**

Both halves are load-bearing. Forgetting it is a request that credits nobody — how watch history and
search stayed anonymous for months. Attaching it wrongly is worse: InnerTube cross-checks the
declared client against the headers and answers `HTTP 400`, so an over-eager middleware would break
playback rather than degrade politely. Seven tests pin both directions.

What still cannot be authenticated, stated rather than implied: **the streams client** (ANDROID
refuses a bearer — the TV player calls exist for the cases that need an account), **comments**,
**channel tabs**, and **music search**. `WEB_REMIX` is a web client, so YouTube Music's own
listening history remains untouched.

## Reading the report itself was the bug (0.1.383, 2026-08-14)

Dewi, having had the WharfFronts diagnosis: *"any weird stuff in the diags i sent you??"*. Six
things, and three of them were the instrumentation lying rather than the app misbehaving. Worth
recording as a class, because every one of them reads perfectly in a **debug** build or in a
**short** session, which is why they survived.

### R8 renames the things we print

Every route line in the release report read `handle=wr3`. `PlaybackQueue` used
`javaClass.simpleName`, and R8 renames `PlayHandle.Video`. The field says which route an item
took — the exact thing that hid the watch-history bug three days earlier — and it was noise.
`PlayHandle.label` is now a literal per case, exhaustive so a new handle cannot be added without
one, and verified **in the minified APK** rather than assumed: `Video`, `LocalVideo`, `Podcast`
and `PodcastFile` are all present as strings in `classes.dex`.

The same fault, worse, in three more places: `wv1: Response code: 403` and `ob1: Source error` are
Media3's `InvalidResponseCodeException` and `ExoPlaybackException`. Those names reach `Diag`'s
error suffix, `playback.lastLoadError`, and the crash report's `exception` / `causeException` —
**and the crashlog server's web index groups by exception name.** An R8 name is stable only within
one build, so the same fault from two versions lands in two groups with names that mean nothing.
`-keepnames class * extends java.lang.Throwable` fixes all four at once; `mapping.txt` confirms
both classes now map to themselves.

### A per-item measurement that never resets is not a measurement

`PlaybackAnalytics` had no `onMediaItemTransition`, so `inFlight`, `loadedTo` and `outstanding`
accumulated for the whole session. Thirteen transitions in ninety-six seconds gave
`18 load(s) in flight, oldest 84804ms` — six of them the same `startedAt` values across four
different videos, because a load issued against a source the player has since released can never
complete, cancel or fail.

The costly one is `loaded to: track--1=3657572ms` against a **24-minute** video. `loadedTo` is
keyed by track name alone and only ever moves forward, so once anything reached 61 minutes the
figure was pinned at the session maximum. That is the number separating *starved* (nothing
buffered — network or URL) from *stuck* (data in hand, still frozen — decoder), and it was
answering "plenty buffered" unconditionally. Its own file already carried two comments about this
exact class of leak (0.1.306, 0.1.359) — both fixed for *cancellation*, neither for transitions.

`onLoadError` also decremented the count without publishing it, alone among the three terminal
outcomes — so the figure was stale-high in exactly the sessions it exists for.

### The rule

**A diagnostic is code, and it fails the same ways code does.** Ask of each one: does it survive
minification, does it reset when the thing it describes is replaced, and is it published on every
path that changes it? All three failures here answer "no" silently and produce a plausible number,
which is worse than producing none. `AnalyticsResetPerItemTest` (instrumented — `LoadEventInfo`
needs an `android.net.Uri`) and `PlayHandleLabelTest` pin them; both were watched failing first,
the analytics one reporting `audio=3657572ms` for a ten-second item.

## Saying what went wrong, in your own words (2026-08-15)

Dewi: *"it would be good to have a free-form text box where I can just tell you a bit more context
about the diagnostics, like the problem I faced in the UX"*. **Send diagnostics** now opens a box
first; what you type becomes the report's `note`.

The field always existed and always said `Sent by hand from Settings`, which the `kind` field
already implies — so every hand-sent report arrived with no statement of what it was about. That is
a bigger gap than it sounds, because a report is four hundred events and the reader's whole problem
is knowing **which moment to look at**. On 0.1.383 the sentence *"wharffronts video not playing,
skipping to another [Rest Is Potatoes] video"* is what made `21:03:48` the interesting timestamp;
without it the trail reads as a video that failed and was skipped, which is the app working
correctly. Six words turned an ambiguous trail into a three-defect diagnosis.

Sending is never blocked on writing one — an empty box still sends, deliberately, because the worst
outcome is a report that never arrives because describing it felt like work. `diagnosticsNote` is
pure and holds the rules (trim, blank falls back, bounded at 2000 chars since the note is uploaded).

Three levels of test, because each covers a different way this can be broken: `DiagnosticsNoteTest`
for the rules, `DiagnosticsContentTest` for the note reaching the report JSON, and
`DiagnosticsNoteBoxTest` driving the real dialog — a box wired to nothing looks exactly like one
that works until the report that needed it, and that test was watched failing against a Send button
that ignored the typed text.

## A heartbeat that repeats itself is not a heartbeat (0.1.385, 2026-08-15)

The same report that confirmed the fixes above carried **52 byte-identical snapshot lines** — 28 of
`at 3033844ms (stopped)` and 24 of `at 1441250ms (stopped)` — because a paused player produces an
identical description every thirty seconds for as long as it stays paused. Half of that four-hundred
entry buffer (202 lines) was snapshot and memory heartbeats.

`ActivitySnapshotter` was already silent when nothing was *happening*. It is now also quiet when
nothing has *changed*, which is a different thing: a repeat is counted and the stretch stated once
when it ends — `...and unchanged for the next 12 snapshot(s), 360s`. Dropping repeats silently would
be the opposite mistake, since a player frozen at one position for twenty minutes is a finding and
would otherwise be indistinguishable from a gap in the trail. The duration is spelled out rather
than left as a bare count, because "×12" means nothing without the interval.

## The other half of the settings, and SponsorBlock (2026-09-06)

Six of the twelve settings never reached a report — `sabrPlayback`, `mediaFilter`, `skipCategories`
and the three home-server fields — so "is SABR on?" and "which categories does it skip?" could not be
answered. They do now; the home-server ones as *presence only* (`configured= signedIn= prowlarr=`),
never the values. SponsorBlock was entirely silent: a report could not tell "no segments for this
video" from "SponsorBlock never ran". It now says `<id>: N segment(s) to skip` once per video and
`skipped Xms -> Yms (skip N of this item)` per skip — a few lines per video at most.

## One send path, and a hold in the corner (2026-11-27)

Every hand-sent report now goes through `ReportSubmitter` (Settings row, Quick Settings tile and shortcut,
and the corner hold), which reports the upload's real outcome by toast and the progress strip, and which never
disables itself: the Settings row used to lock after one send (a saved flag never reset), so a second report needed an app
restart. Holding the top-right corner of any `MainActivity` screen for 1.5 s takes a window screenshot (PixelCopy) and opens
a bottom sheet with a note box, screenshot previews, Add screenshots and Send. Setting: "Hold the top-right corner to send a
report", on by default; off in the kid lock; signed-out phones get the GitHub dialog without a picture.
See [ADR 190](../adr/0190-hold-the-top-right-corner-to-send-a-report-and-a-report-never-blocks-the-next.md).

## A button on top of the Library (2026-12-29)

The first thing on the Library page, above Carry on, is **🐞 Send a report**: full width, 72 dp high or more. Dewi asked for an easier way
than Settings. It is the same `SendReportRow` as Settings → "Send diagnostics" (`ui/report/`), told where it stands by `ReportPlace`: the
same box, the same `ReportSubmitter`, the same line about how reports stand, and the GitHub way when reports do not go home. Here that line
takes the place of the help line, so at the ordinary letter size the button stays 72 dp high and nothing below it moves under a finger when a
report starts to wait or is sent. A report sent from there says so in the log ("report from Library") and, when nothing was typed, in its
note. It is not there while the kid lock is on.
Settings, the tile, the app-icon shortcut and the corner hold stay as they are.

## More kept tags, `radio.live`, and a quieter `home jobs` (2026-11-27)

`Breadcrumbs.KEPT_TAGS` now also holds `radio`, `discover`, `download`, `fullscreen`, `codec` and `advance` (12 hours, 1,000
lines), and since 25 Dec 2026 `tee`. The state block has `radio.live`. `home jobs (tick)` lines were 29% of one report's ring (a progress change every
2 s for 68 minutes); `JobsLog` logs a change of state in full and otherwise one count every 30 quiet reads.
Tests: `BreadcrumbsKeptLaneTest`, `JobsLogTest`.

## Reports reach the Pi on their own, when there is signal (2026-12-04)

Dewi's train journey of 3 Dec: reports were kept on the phone (nothing lost), but nothing retried until a launch or a tap, a
report made at 09:35 arrived at 19:08, each 1.4 to 1.7 MB report timed out as plain JSON, a 28 s state dump was rebuilt on every
attempt and went before the newer reports, and one report was stored twice after a lost reply. See
[ADR 206](../adr/0206-diagnostics-reach-the-pi-on-their-own-when-there-is-signal.md) for the decisions and why.

| Piece | Where | Job |
|---|---|---|
| `ReportDrainWorker`, `WorkManagerReportRetry` | `:app` `diagnostics/` | WorkManager unique work `report-drain`, `CONNECTED` (mobile data included), back-off from 30 s; runs one drain and returns `retry()` while anything is left |
| `DiagnosticsUploader.drain(trigger)` | `:app` | the ONE drain: launch, tap, background work, network came back. Reports first, newest first; then states; per-item time budgets; 8-minute pass budget |
| `SendBudget` | `:app` | the time allowed per post: 30 s plus the body at 4 KB/s, 45 s to 6 min |
| `StateCache` | `:app` | the state dump built once and saved to `diagnostics/state-cache.gz`; reused for 3 hours; deleted when nothing waits for it |
| `DiagnosticsStore.prune` | `:app` | caps: 50 reports, 40 MB, 14 days, oldest first, every drop logged with its reason |
| `WaitingReports` | `:app` | what waits and why, for the one line Settings shows (`ReportStatus`, ADR 269) |
| `POST /ingest/gz`, `X-Totum-Report-Key` | `tools/crashlog-server` | the gzipped route, and the key that makes a repeat post answer with the first id |

What happens on a bad link: the report is written; if the send fails (or there is no network) a worker is queued; when the phone
has a validated network the worker posts every report (gzipped, newest first) and then the states, and when it delivers it posts
the quiet notification "✅ N reports reached your Pi". A report is deleted only when the sink accepted it. An attempt made with
no network does not count towards the state's give-up cap. Both deploy orders work (README of the sink explains the fallback).

Logs, all `diagnostics`: `<trigger>: uploading N item(s), K KB on the phone (R report(s) to send, S owed a state)`, one line per
report with its kind, size, HTTP code and how long the post took out of how long it was allowed, `no report was answered (N
tried), so no state is built or sent this pass`, `this pass used up its time budget of N s; M item(s) left`, `saved state … reused
… not built again`, `… not counted against its 5 attempts, because the phone has no network`, `retry queued after <trigger> (…)`,
`dropped report … without sending it: <reason>`, and in the worker `background drain starting (attempt N), queued because: …`.
Never a report body or a token.
Tests: `DiagnosticsUploaderTest`, `ReportSinkTest`, `ReportDrainTest`, `StateCacheTest`, `DiagnosticsStorePruneTest`,
`tools/crashlog-server/tests/test_ingest_gzip_and_keys.py`.

### In parts, from where it stopped (2026-12-24, ADR 263)

This changes four things said above: a bad link no longer uses up a state's attempts, a pass cannot outlast its 8 minutes, the
wait between background passes stops at 15 minutes, and "sent" is about the person's own report. See
[ADR 263](../adr/0263-a-report-goes-in-parts-and-goes-on-from-where-it-stopped.md) for the protocol and the numbers.

| Piece | Where | Job |
|---|---|---|
| `PartUpload` | `:app` `diagnostics/` | one body, a slice at a time, going on from what the sink says it holds; knows nothing of HTTP |
| `PartSizer`, `PartPacer` | `:app` | how big the next part is, and how soon it may start under nginx's limit |
| `PartSentLog` | `:app` | `part-sent.tsv`: how far each upload got, across a restart |
| `ReportSink` | `:app` | one plain post for a small body, parts for a big one, whole again for an old sink |
| `BackgroundDrain.next` | `:app` | when the next background pass runs |
| `parts.py` | `tools/crashlog-server` | the slices held on the Pi, and their bounds |

One log line per upload in parts: `dewidebug state in parts: N bytes, went on from M, the sink last said it holds H; P part(s)
landed, F failed, W told to wait, part sizes …, T ms; <why it ended>`. State block: `reports.waiting`, `reports.partSent`.
Tests: `ReportPartsTest`, `ReportsGetThroughABadLinkTest`, `PartPiecesTest`, `ReportDrainTest`, `ReportSubmitterTest`,
`tools/crashlog-server/tests/test_parts.py`.

### One wording, a crash queues its drain, a refusal is set aside (batch C, 2026-12-04)

- **One family of words** (one line, and new words, since ADR 269, below). Every place that says a report is kept on the phone uses the same strings (`report_strings.xml`:
  `report_waiting_by_itself` "📤 Report waiting, will send when there's signal", `report_waiting_by_hand` when sending by
  itself is off, `report_refused`): the Settings row after a send, the crash screen, the Settings count and the
  announcement. The message in passing has shorter words for the same (`report_toast_…`, ADR 291). `ReportWordingTest` fails when a screen words it differently. The 📦 Send-my-state tile is left alone (it sends a
  dump, not a report).
- **The crash handler enqueues the unique `report-drain` work** (`CrashReporter` → `handOff`, `settleBeforeReturning`, at most
  1 s, `runCatching`), so a crash on a train does not wait for the next launch to be queued. `WorkManagerReportRetry.existingDrain`
  no longer blocks the caller for 2 s.
- **A refused report is set aside** (`DiagnosticsStore.setAside` → `diagnostics/refused/`, newest 20 kept) after one refusal
  with a 4xx the sink would repeat (`SinkReply.refusesThisReport`: not 401, 403, 404, 405, 408, 429), logged with status and
  size; the row says "❌ … set aside". `ReportFate.Refused`.
- **A state's age is stated.** `StateAge.words` ("state captured 2 h 14 min before it was sent") goes in `X-Totum-State-Age`
  and the sink report page shows it with 📦; the `dewidebug report <name>: <age> (reused=…, ageMs=…)` line is in the log.
- **Storage hardening on the Pi's sink:** atomic post-key claim (`503` busy while another upload holds it), oversize bodies
  marked `partial`; see the sink README.
- **Not covered:** the crash-time WorkManager enqueue on a real device (the scheduler is a fake in the JVM tests), a real 4xx
  from the real sink, and `CrashReporter.reportNonFatal`, which still has no callers (reported to Dewi as a question).
Tests: `ReportWordingTest`, `DiagnosticsUploaderTest` (set-aside, 403 kept, crash settle, state age), `ReportDrainTest`,
`DiagnosticsNoteBoxTest` (instrumented), `tools/crashlog-server/tests/test_ingest_gzip_and_keys.py`.

### A report is listed only once it is whole (2026-12-17)

`DiagnosticsStore.write` used to create `<time>-<uuid>.json` and then write into it, so for the length of the write the file
was listed by `pending()` while empty or half-written. `QuickReportOverlayTest` caught it once (`JSONException: End of input
at character 0`: it waited for the new file and read it before its contents landed). The real readers had the same window: a
drain that started meanwhile (`DiagnosticsUploader.sendFreshReports` picks the newest pending file) could post a truncated
body. The sink accepts any body and stores an unparseable one as it came (`_write_report`, `parsed` left empty), so the
phone, told it was accepted, deletes its file: the report arrives as a fragment and the whole one is gone. Whether that has
happened on a phone was not checked against the sink's stored reports; the window is the length of one write, longer for a
report carrying screenshots.

Now `writeIn` writes `<name>.partial`, which `pending()` does not list (its extension is not `json`), and renames it into place
in the same folder, which is atomic. A correctness fix, not a behaviour change: the same reports are written, kept and sent.
If the rename fails the partial file is deleted, the log says `report <name> (N bytes) could not be moved into place …`, and
`write` throws `IOException`, as a failed write already could. A `.partial` file more than an hour old was left by a process
that died mid-write; `prune` deletes it and logs `half-written report <name> (N bytes) removed …`.
Tests: `DiagnosticsStoreWriteTest` (JVM, 6: these 3, and since ADR 252's review 3 for the exit report's write that never
pushes out a waiting report).

## A state dump in little memory, that gives way (2026-12-24, ADR 266)

For a large library a build took 22 to 60 s and up to hundreds of MB, one was thrown away as it finished, and the app was very
probably killed during others. See [ADR 266](../adr/0266-a-state-dump-is-written-a-row-at-a-time-gives-way-and-is-not-tried-for-ever.md)
for the numbers and the reasons. **What a dump holds and what is redacted did not change.**

| Piece | Where | Job |
|---|---|---|
| `StateDump.build`, `JsonStream`, `StateScrubber` | `:core:data` | makes, cleans and writes one row into gzip before the next |
| `Needs`, `TextGlance` | `:lib:common` | say which redaction rules could match a text, so the others are not run on it |
| `StateDumpSource` | `:app` | one build at a time on a quiet thread; waits up to 30 s for room to begin |
| `BuildRoom` | `:app` | asked before every row: when memory dips it clears the build's own rubbish (at most once in 5 s), then stands still up to 20 s, then stops the build |
| `MemoryRule` | `:app` | how much memory the phone must have, for a person's report and for a background one ([ADR 269](../adr/0269-a-state-goes-on-a-phone-that-is-nearly-full-and-one-line-says-how-a-report-stands.md)) |
| `BuildMeter` | `:app` | time, processor time and memory of each stage and each list read, and what the phone has left |
| `UsageFacts` | `:app` | picks the newest usage events while they are read, so the rest are never held |
| `SharedBuild` | `:app` | a build outlives its pass by 10 s, and is shared by whoever asks meanwhile |
| `StateBuildJournal` | `:app` | `diagnostics/state-builds.notes`: a build began and how it ended; one the app did not live through costs its reports three of their five attempts, so after two they go without their state |

In a report's state block: `stateDump.last` (how the last build went, with its numbers), `stateDump.earlier` (the four before
it, also the failed ones), `stateDump.notBegun` (the last time the phone had no room to begin), `stateDump.lastUnfinished` (the
stage and memory of the last build the app ended during) and `stateDump.sentWithout`. The same lines are in the next dump, as
its last field, `builds`. In the log, tag `diagnostics`: `state dump built in …`, `state dump not built: stopped at the stage
"…"`, `the state build waits: …`, `the state build cleared its rubbish at …`, `the state build stood still for …`, `nobody waits for the state build any more …`, `the app
ended while a state was being built …`.
"📤 Send my state to Claude" and its Quick Settings tile keep nothing owed, so they say "⚠️ The phone is low on memory, so nothing
was sent. Try again in a while."
Tests: `LargeStateDumpTest`, `StateGatheringTest`, `SkippedRulesChangeNothingTest`, `StateDumpSourceTest`, `SharedBuildTest`,
`StateBuildJournalTest`, `DiagnosticsUploaderTest`; instrumented `StateDumpMemoryTest`, `RedactionOnThePhoneTest`.

### One line says how a report stands (2026-12-24, ADR 269)

`ReportStatus.of` is the only place that words it, for Settings and the crash screen (`ReportStatusLine`); the message
in passing is `ReportFate.toastText`, the same in at most 36 characters.

| What has happened | The line |
|---|---|
| The Pi has the report, its details are being sent | ✅ Report sent. 📤 Extra details are on their way |
| … but the phone is short of memory | ✅ Report sent. 📤 Extra details follow by themselves when the phone has memory to spare |
| … but there is no signal | ✅ Report sent. 📤 Extra details follow by themselves when there's signal |
| … and part of them is there | ✅ Report sent. 📤 Extra details are 60% sent and go on from there |
| … but sending by itself is off | ✅ Report sent. 📤 Extra details did not go. Sending by itself is off, so tap send to send them |
| Everything is there | ✅ Report and details sent |
| The details were given up | ✅ Report sent. ⚠️ The extra details could not be added |
| The Pi refused the newest report, also while an older one waits for its details | ❌ Your Pi refused the report, so it is set aside on the phone and will not be sent again |
| The report itself has not gone | 📤 1 report waiting (9 KB), it will send when there's signal (or the reason that applies) |

`WaitingReports.why` is about reports and `detailsWhy` about details, so a reason about details is never given for a report. The
late notice reads "✅ 1 report reached your Pi" and "📨 It had been waiting on this phone".
Tests: `ReportStatusTest`, `ReportWordingTest`, `DiagnosticsUploaderTest`, `UsageFactsTest`; instrumented
`OneLineSaysHowReportsStandTest`.

## The trail on disk is added to, not written again (2026-12-25)

`EventTail` adds the lines that are new every 10 s and makes the file short again after 1,000 of them, through a new file and a
rename ([ADR 168](../adr/0168-home-torrents-hold-together-retries-shown-main-file-first-and-a-fixed-remux.md), amended). The vitals
`eventTail.bytesAdded` and `eventTail.wholeWrites` say how much was written since the app started; the "restored N event(s)" line says how
many lines the file held, and a warning says how many could not be read.

## Why the last process ended, from Android's own record (2026-12-22, ADR 252)

Our handler sees only uncaught JVM exceptions. A native crash, an ANR, the low-memory killer or the freezer ends the process
with nothing written, and report `20261222T061227` showed four restarts in eight minutes with no crash report and nothing that
said why. Android keeps its own record of every end (`ApplicationExitInfo`), and the app now reads it at every start:

- **When:** `installCrashReporting` launches the read on the app scope (`Dispatchers.Main`, so it runs once `onCreate` has
  returned and `EventTail` has put the dying process's trail back) and does it in `Dispatchers.IO`, with no delay. Never under
  instrumentation; `exits.lastRead` then says so.
- **Where:** `readProcessExits` (`app/…/diagnostics/ProcessExitsReader.kt`) is the only Android code. The decisions are in
  `:core:data` `data/diagnostics/`: `ProcessExits` (the marker, the lines, the report, the state block), `ExitReasons` (which
  ends are unexpected, every code in words) and `ExitTraces` (the bounded trace excerpt).
- **Each end once:** a marker (`files/process-exit-marker.txt`) holds every handled end as its (end time, pid), so a clock that
  jumped back cannot hide an end or send one twice. With no marker every record Android holds is handled. It moves only once
  the report is written.
- **Logged:** one `[exits]` line per new end, kept 12 hours: when and how long ago, pid and process name, the reason and
  Android's description in words, the status (`signal N`, `exit code N`), the importance in words, pss and rss in MB, and the
  handling with its reason.
- **Reported:** the unexpected ends (the table in ADR 252) go in ONE report of kind `exit` per start, through
  `CrashReporter.reportExits` → the one `buildReport` → `DiagnosticsStore.writeWithoutDisplacing` → the uploader's drain. It
  never pushes out a report still waiting: with 50 waiting, or past 40 MB with it, it is not written, the `diagnostics` log
  says why, and the marker stays so a later start tries again (CodeRabbit's review of PR #85). `exception` is `process
  ended: <reason in words>`, `message` Android's description, `note` lists every end, and `exits` holds each end's fields and,
  for the newest three, `trace`: an ANR's text, run through the report redactor (`reportRedactorFor`) and cut to 20,000
  characters, each cut said. A native crash's trace (its tombstone) is **never read**, by its reason, and any other binary trace
  is not included (a tombstone carries raw memory where a token can sit); the excerpt says so. Android's description goes through
  the same redactor, in the `[exits]` line too. A low-memory, "other" or freezer end is
  reported only while the process was perceptible or more important (on screen, a foreground service, visible, playing sound);
  one of a background or cached process is logged only. A Java crash is logged as already reported only when the handler noted
  writing its report (`files/reported-crashes.txt`, same pid, the death at most 10 minutes after the note, as the "keeps
  stopping" dialog can hold the process); otherwise it is reported. The app ending itself, a
  permission change, a stop by the person (a swipe away from Recents is one: Android files it as "user requested", sub-reason
  "remove task"), a package change and an update are logged only. No state dump follows an exit report: the state would be the
  new process's.
- **State block:** `exits.lastRead` (when, how many held, new, first read, reported with the file name, already reported,
  logged only) and `exits.recent` (the newest eight records with their per-item detail). The exit report carries its own read
  (`reported=N in the report being written now`); one that was not written says `reported=0 (N to report NOT written; the next
  start tries again)`, in the first use too. First use: `PROCESS_EXIT_READ`.
- The report's `memory` field now comes from `memoryNow` (`diagnostics/MemoryNow.kt`), shared with the channel check's lines;
  it starts from `:core:data`'s `jvmHeapNow` and gains `nativeHeap`.

Not covered by a JVM test: `readProcessExits`, `CrashReporter.reportExits` and the handler's crash note themselves (they need
`ApplicationExitInfo`, a `Context` or a real crash); every decision they hand to is (`ProcessExitsTest`, `ExitTracesTest`). Not
yet seen on a phone.

**Send my state (2026-12-24)** in Settings reads whether a send is running from the progress strip. It used to remember
that for itself, and stayed greyed out if the page was left while a send was going on. Test: `SettingsWorkOutlivesThePageTest`.
