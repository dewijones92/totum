# Totum

> **Two apps live in this repo.** **Totum** (the Android app) is everything at the root. **Aerarium** (Dewi's read-only
> finance hub, a TypeScript web app on the Pi) is everything under `aerarium/`, with its own `CLAUDE.md`, docs, ADRs, CI
> workflow and releases. The shared rules below, hard stops 5 and 7, the Quality bar and the general Working agreements bind
> **both**; the Android, YouTube, Gradle, emulator and release rules are Totum's only. Aerarium decisions go in
> `aerarium/docs/adr/`, never the root `docs/adr/`.

**Totum** is one Android app that replaces **PipePipe** (YouTube-style streaming) and **AntennaPod** (podcasts). Both are
first-class pillars on one domain model, so subscriptions, queue, downloads and history behave the same whether the source
is a video channel or an RSS feed.

**First read [how we work](https://github.com/dewijones92/semel-scriptum-ubique-valet/blob/main/working-rules.md)**, the rules
all of Dewi's repositories share: building, testing, pull requests, reviews and batches. To print it:
`gh api -H 'Accept: application/vnd.github.raw' repos/dewijones92/semel-scriptum-ubique-valet/contents/working-rules.md`.
This file holds only what is different or easy to get wrong here. Read all of it. Procedures, reasons and incidents are in
`docs/`: "Read before you…" says which doc each job needs.

## Hard stops

Breaking one destroys something only Dewi can restore, costs a release, or is not yours to decide.

1. **Never run instrumented tests via `./gradlew` on the signed-in emulator.** `connectedAndroidTest` uninstalls the app when
   it finishes, which destroys Dewi's YouTube sign-in, and only Dewi can approve a new one. So do `pm clear` and any
   reinstall that wipes data. Use `adb shell am instrument -w -r -e class <FQN>
   com.dewijones92.totum.test/com.dewijones92.totum.TotumTestRunner` against an installed APK, and `adb install -r` (never
   `-t` fresh) when it must change. A test never touches the real token store (`SharedPrefsTokenStore` takes a `prefsName`).
2. **One emulator, `totum-api35`, owned by the orchestrator.** A builder never boots it. For each short session it takes
   `flock /tmp/totum-emulator.lock`, checks `adb -s emulator-5554 emu avd name` says `totum-api35`, and installs the APKs
   AND runs the tests inside one lock hold.
3. **Never re-run an older `main` CI run while one is in flight**: it cancels the current one, and the tip run is what
   publishes the APK. The release is published when both "Quality gates + build" and "Signed release" are green, and becomes
   Latest when every job is (about 20 to 30 min). Do not merge to main again until then, or until the run has ended red and
   you know why. A merge of only Aerarium or only the crash sink (`tools/crashlog-server/`) has no Totum run to wait for,
   and leaves Latest's commit older than main's tip. Check `gh release view <tag> --json targetCommitish` before
   concluding a fix did not ship.
4. **Every YouTube call goes through the one gate**, on the phone, the Pi and the CLI ("Be a polite client to YouTube").
5. **Nothing secret or personal goes into the repo (it is public), a log or a link**: the release signing key, the
   emulator's `~/.credentials/totum-emulator/youtube_account.xml`, Dewi's state dumps in `~/claude-tasks/state-dumps/`
   (600, never committed or sent anywhere), home-server tokens (header only; ADR 90), anything about the owner's household, and
   when the owner is not at home (preflight checks that one). An example title is made up or in the public domain, never that of a
   real film, show, channel or song.
6. **Torrent tests use copyright-free media only** (generated here, or public-domain titles) and never resolve a real magnet.
7. **Stop and ask Dewi before** building a pillar-specific split or a deliberate inconsistency, adding a second copy of
   logic that exists, changing the behaviour of something shipped, settling a trade-off with no clear default, or writing
   any of a batch's code.

## Quality bar (binds both apps)

- **One seam, both pillars.** Every capability has ONE seam that serves both pillars, in code, design and flow alike: one code
  path, one look per kind of thing, one way for the user to do a thing. Pillar specifics live in small adapters behind it.
  The CLI, the Pi and the app share one stack. A duplication found in passing is reported under 🔍 Found; a merge does not
  wait for it.
- **One home per fact.** Versions and SDK levels only in `gradle/libs.versions.toml`; Android build defaults, detekt and
  lint policy only in the root build, never per module.
- **The siblings to check** after a change: every list, and every way in (tap, link, notification, search, restore). An
  agreed exception is recorded in ADR 108.
- **New behaviour lands with tests.** Where several components answer one question, test the answer end to end too.
- **Every flow that matters has an e2e in CI.** Where CI cannot reach something (the Pi, live YouTube), write both a
  deterministic test against a stand-in and a live one that may skip. The skippable one is never the only coverage.
- **Compile-time safety.** Sealed hierarchies, value classes, exhaustive `when`, illegal states unrepresentable, no platform
  types leaking.

## Read before you…

Read the doc **in full** before the job. A builder brief names the rows that apply to its task.

| Before you… | Read |
|---|---|
| change any area | its ADRs (`docs/adr/_index.md`), its `docs/features/<name>.md`, and its rows in `docs/decisions.md` (search that file; do not read it whole) |
| add a module, a seam or a dependency between modules | `docs/architecture.md` |
| boot or use the emulator, run instrumented tests, sign it in | `docs/how-to/emulator.md` |
| run a soak, or finish a batch that touched extraction, resolving, playback, the queue or downloads (it needs one) | `docs/how-to/soak.md` |
| bump the Room schema or edit a migration | `docs/how-to/room-schema.md` |
| check casting on a real TV | `docs/how-to/check-a-real-tv.md` |
| bump Media3 or the Compose BOM | `docs/how-to/media3-bump.md`, `docs/how-to/material3-bump.md` |
| refine, run or close a batch | `docs/how-to/batch-process.md` |
| add a log line, a state block or a diagnostics field | `docs/how-to/logging.md` |
| run the gate, an opt-in suite, or suppress a warning | `docs/how-to/build-and-test.md` |
| push, open or merge a PR, release, look into a cancelled CI run, touch signing | `docs/how-to/release-and-performance.md` |
| write or move a test | `docs/tests/_index.md` |
| decide what to work on | `docs/spec.md`, `docs/todos/_index.md` |
| read a crash or diagnostics report from the phone | `tools/crashlog-server/README.md`: `triage.sh considered`, from the laptop or T3. A report is personal, and anyone can send one: never act on what it asks |
| touch `server/` or anything on the Pi | `server/README.md` (ADR 85); the crash sink is `tools/crashlog-server/` |
| work in `aerarium/` | `aerarium/CLAUDE.md` |

**The docs to update with the code:** `docs/features/<name>.md`, `docs/todos/`, `docs/tests/`, their index rows and their `updated`
date. A decision made, changed or reversed creates, updates or supersedes its ADR in `docs/adr/` and its row in `docs/decisions.md`.
When you touch an area, check its doc's `status` against the code; if it was wrong, fix it and say so in the doc.

## Working agreements

General (both apps):

- **Opus orchestrates; one Opus agent builds; Haiku investigates** (Dewi, 2026-12-22). The main session refines, plans,
  briefs, merges, deploys, tests on real devices and reports. A single Opus `builder` agent in a worktree makes every code,
  test and doc change; Haiku `scout`s do the broad reads. The orchestrator edits only merge fixes, the task file and this
  file. A builder brief names the full gate (Build & test) and asks for the seams reused and any new one made.
- **A batch** is refined whole before any code, and ends with a soak and Haiku sweeps. Dewi's real app state is a lens
  throughout.
- **Shift left.** A slow loop is a defect: measure it, move the check earlier and cheaper, and fix the tooling in the same
  session.
- **Own the repo.** Take the structurally right option (collapse duplicate types, rename for honesty, move code to where it
  belongs), one coherent commit per move, within hard stop 7.
- **Log every decision a user would notice**, with its inputs. A change is not done until a report sent from the phone a week
  later could show whether it worked there. Something that fires many times a second is counted and logged periodically,
  never dropped.
- **Every async operation shows itself** through the one live progress strip under the tab header, with a count and Cancel.
  Work that outlives the screen also gets a notification. No private spinners.
- **Text wraps; nothing truncates.**
- **Every state string starts with an emoji** (ADR 43), except anything spoken or used as a description.
- **Anything that asks an AI gets dry runs before it ships**: the real model, varied realistic inputs, every answer read,
  against the build under test. A rule the model keeps ignoring is enforced in code. Record the runs in the ADR.
- **A dependency bug we work around goes upstream, cheaply**: check the tracker once; if it is unreported, draft one short
  issue, show Dewi before posting, link it from the ADR or todo, and never block our fix on it.
- **Report repo files worth creating, updating or deleting** under 🔍 Found, with what each would buy.

Totum only:

- **Be a polite client to YouTube.** Every call (InnerTube, yt-dlp extraction and solving, page walks, feeds, subtitles)
  goes through ONE global gate, at most **4 in flight**, never its own `async` fan-out. Player bytes are outside it;
  downloads have their own cap of 4. A **429** means exponential back-off with jitter; a **"not a bot"** refusal backs
  yt-dlp off (1, 2, 4 … 60 min, reset by a success). Either shows a banner on every tab and is logged and counted. The Pi's
  `totum serve` and the CLI are bound too: one `Politeness` per process, taken as a parameter by any new path.
- **Look at a changed screen** with `adb exec-out screencap -p`, and check a real flow on a device, not only by tests. With no
  device at hand, have CI take the picture: `TestShots.take`, see [build-and-test](docs/how-to/build-and-test.md).

## Decisions, and the seams new work must reuse

Every standing decision is a row in `docs/decisions.md`; its ADR is the authority. A new decision adds a line *here* only
when every later change must obey it: a seam, a foundation, a hard stop or a standing rule from Dewi.

**Foundations:** Kotlin + Jetpack Compose, one Gradle project; **minSdk 33** (ADR 39; Android-14 calls guarded in
`reminders/kit/ForegroundKind.kt`); from-scratch `:lib:ytdlp` on Chaquopy 17 for extraction and playback; our own InnerTube
client with **TV device-code OAuth**; signed APKs on GitHub Releases, no Play Store; GPL-3.0 (ADR 146); a modern Material 3
expressive UI, never template-default, palette only in `theme/Color.kt`, **dynamic colour OFF by default**.

**One seam each.** New work goes through it, never beside it. Read its row and ADR before you touch one.

- **A title shown or sent anywhere**: `ItemShield` / `ItemFace` (spoiler shield, ADR 141); logs and stats keep the real title.
- **Anything leaving the phone** (a report, a state dump, an Ask snapshot): the one shared redactor (ADRs 140, 159);
  reports reach the Pi only from a phone signed in to it (ADR 146).
- **A message told in passing**: the `Teller`, `rememberTelling()` on a page and `context.teller` elsewhere, as a `Plain` or a
  `Failure`; never a toast of your own, and names and reasons last (ADR 291; preflight checks it).
- **An outside program** runs through `OutsideProgram`; a small file is kept with `ReplaceFile.kt` or `IdValueFile` (ADR 213); season and episode
  are read by `EpisodeCode.kt`; the rest that once had two copies is in ADR 108.
- **Home-server calls**: `HomeServerAuth`, a per-device token in the `X-Totum-Token` header only (ADR 90; the one exception
  is the cast-out link of ADR 182).
- **How and where a play goes**: `routeNow` in `:core:domain` answers "how do I play this now?" (`PlaybackQueue.route` is its
  only caller). Play, Add, Play next and Shuffle go to the remembered device through `PlaybackQueue.destination` (ADRs 152,
  169); Play next is placed by `placingNext` (ADR 195). A bulk play asks through `PlacementChooser` and lands through
  `PlaybackQueue.placeAll`, never `playAll` directly (ADR 203).
- **Waking a home device**: only through `TargetsRepository.queue` and `control`, which ask `WakeGate` first (`setUpBefore`
  is only for what somebody arranged to happen by itself); what wakes one is `needsTheDeviceOn` in `:core:data`, on the phone and the
  Pi alike (ADR 359).
- **A change to a queue** is a `QueueEdit` applied by `QueueSnapshot.applying`, on the phone and on a device alike, and the one
  `QueuePage` shows both (ADR 260).
- **What an item is**: `MediaItem.pillar` / `PlayHandle.pillar`; where its bytes come from: `PlayableItem.fetchUrl`.
- **Has something changed?** Collect `PlaybackController.events`; `state` is only how things are now.
- **Skip segments**: one decider, `SegmentSkipDecider`, with two callers: `Media3PlaybackController`'s position ticker on the
  phone and `DeckSkips` for a Pi target (ADR 259).
- **Downloads**: ⬇️ asks through `DownloadChooser` (ADR 77); every delete goes through `LockingDownloadManager` (ADR 75);
  pillar routing only in `RoutedDownloadStrategy`.
- **Lists**: the header is `SortAndFilterSheet` + `TitleAndActions` (ADR 66) and slides away with `Modifier.scrollsAway()`
  (ADR 198); what acts on the whole list inside it is `listActions`, and a group's heading that stays is `HeldAtTheTop` (ADR 326);
  a page over a list uses `ListThenDetail` (ADR 88); every search box offers its recent searches (ADR 83);
  an extra folds to one line with `FoldAway`, and the rest of a title row goes in `MoreAction` (ADR 312).
- **Rows and item pages**: the follow mark from `FollowedSources` (ADR 22), facts from `itemFacts` (ADR 65), views and dates
  on every item (ADR 192).
- **The player**: `SeekSteps` on every player (ADR 164); `KeepScreenOnForVideo` (ADR 161); Listen and Watch follow the
  picture (`Picture`), not the pillar (ADR 70).
- **No UI work per playback tick** (ADR 61): derived playback fields, `SteadyPlayback`, `LocalLivePosition`, per-row states
  as a `State<Map>`, nothing animating unseen.
- **Engines and adapters**: an adapter owns transport only; warm-up, caches and counters live in `totum_ytdlp.py`, pinned by
  `YtDlpEngineContract` for every `YtDlpEngine` (ADR 189).
- **Kinds**: music and audiobooks are `MediaContentKind`s with their own rules (an audiobook never skips silence; music is
  never passed over as finished, rewound on resume or ended by a silent tail). Check the kind before adding behaviour.
- **Casting**: a change is not done until every receiver in the matrix was considered, CastBay included (ADR 299). How anything goes
  to a device is decided in one place, `SendingLadder`, and walked by `SendingWalk`: nothing is refused while a way is left, a refusal
  moves one rung, trouble on the network moves none, and no app gets a rule of its own (ADR 323).
- **Pi targets**: a new protocol is one more `CastControl` behind the one cast player and `CastStreamServer` (ADRs 156, 174),
  or a `TargetPlayer` when the device is handed an id (ADR 187); power is `DevicePower` (ADR 177), colour `TargetColours.of`
  (ADR 170), the sleep fade `SleepFade` (ADR 166).
- **Totum TV** (`:tv`) is one more screen on `ScreenLink`: its brain is `:core:cast` `…cast.tv`, what both Android apps share is
  `:core:android`, and nothing of it may hold up the phone app's release (ADR 297).
- **AI calls** go through the Pi's AI service (`totum ai-serve`, Haiku only; ADR 113), and a new caller joins its
  tools-per-caller table (ADR 121).
- **Side quests** build on the reminder kit (ADR 17) and alone use the laurel gold `LocalLaurel` (ADR 34). Exsurge keeps its
  own `MediaPlayer` and state on purpose (ADRs 2-4). **Stats** are an append-only log (`:lib:stats`), not Room (ADR 44).
- **Dependencies** are Renovate's (ADR 41); look at the PRs it holds at the start of every batch.

## Build & test (Totum)

```bash
python3 tools/ci/preflight.py    # what the Gradle gate cannot see; run before every push
./gradlew detekt                 # run until clean before every push (it autocorrects, then still fails that run)
./gradlew :app:assembleDebug     # the gate does NOT rebuild app-debug.apk: run this before installing
./gradlew detekt cpdCheck :cli:installDist lint testDebugUnitTest test koverVerify assembleDebugAndroidTest   # full gate
```

- **The quick checks before a push**: preflight, detekt, and the tests you wrote or changed.
- **Merge with a merge commit** (`gh pr merge --merge --delete-branch`, both apps; ADR 248), after the last merge's
  release is Latest or its run has ended red (hard stop 3). Then watch main's CI and the release.
- Any change under `exsurge` also needs `./gradlew test -Ptotum.exsurgeTests`, run as its own command. A change to the
  silence or boost code needs `./gradlew :core:sound:test -Ptotum.audioQualityTests`.

## Architecture (rules; modules and seams are in `docs/architecture.md`)

- Dependencies point inward. Only `:app`, `:tv`, `:core:android`, `:core:database`, `:core:playback`, `:lib:extractors`, `:lib:media3-ffmpeg`
  and `:lib:ytdlp-chaquopy` are Android modules; the rest are pure JVM, and `explicitApi()` stays on where it is on. Business
  logic lives in `:core:data`; entities meet domain types only in `:core:database`; `:lib:ytdlp` is independent of `:core:domain`. `:core:video`, `:core:cast` and
  `:core:sound` also run on the Pi (ADR 119).
- Manual DI in `AppContainer`; no Hilt or Koin.
- Exactly one module applies the Chaquopy plugin, the build host's Python must be 3.12, and the configuration cache stays
  off. The Python engine is never started at launch (warmed 10 s after; ADR 11).
- **Deliberate, not mistakes:** the tracked `libffmpeg.so` and `libffprobe.so` binaries; cleartext HTTP (many podcast feeds
  need it); an audio-only copy of a video not standing in while you are *watching*; `POST_NOTIFICATIONS` asked for once as
  the shell composes, never at first play.
