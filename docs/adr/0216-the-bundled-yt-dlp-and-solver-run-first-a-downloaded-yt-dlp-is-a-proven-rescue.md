---
title: The bundled yt-dlp and its solver library run first, and a downloaded yt-dlp is a proven rescue only
kind: adr
status: accepted
updated: 2026-12-08
---

# 216. The bundled yt-dlp and its solver library run first, and a downloaded yt-dlp is a proven rescue only

- Status: Accepted
- Date: 2026-12-08
- Builds on: [ADR 11](0011-make-switching-to-video-fast.md) (the Python engine is never started at launch),
  [ADR 12](0012-solve-youtube-challenges-in-v8.md) (the solver library and how yt-dlp finds it),
  [ADR 189](0189-an-adapter-owns-transport-only-policy-is-shared-and-pinned-by-the-contract-suite.md) (policy lives in the shared bridge, the adapter is transport)
- Changes: the "yt-dlp self-updates to the latest on every launch" behaviour described in `docs/architecture.md`

## Context

Report from the Pixel 4a (app 0.1.1041, 2026-12-06): every YouTube extraction failed with `Challenge solver lib script version
0.8.0 is not supported ... supported version: 0.9.0`, then `No usable challenge solver lib script available`, then `Requested
format is not available`. Nothing in the app had changed. The in-app updater (`YtDlpUpdater.ensureLatest`) had moved yt-dlp to
2026.12.06 on launch, and that release accepts only `yt-dlp-ejs` 0.9.0 (`vendor.VERSION` in
`yt_dlp/extractor/youtube/jsc/_builtin/vendor/_info.py`; yt-dlp compares major.minor and the SHA3-512 of both solver scripts).
The build had installed `yt-dlp-ejs` unpinned at 0.8.0 (`lib/ytdlp-chaquopy/build.gradle.kts` line 30 before this change),
and `totum_bootstrap.activate` answered "active" after nothing more than `import yt_dlp`. The downloaded yt-dlp replaced a
working pair with a pair that could not solve a single challenge, and nothing checked it or backed out.

Dewi, 2026-12-08: the pair that shipped is used first; a downloaded yt-dlp is only a rescue for when that pair fails on
YouTube; it must pass a self-check with a compatible solver before it is kept; and there is no more silent "always take the
latest".

## Decision

1. **The pair is pinned in the build.** `gradle/libs.versions.toml` holds `ytdlp` and `ytdlpEjs`; Chaquopy installs exactly
   those (`yt-dlp==X`, `yt-dlp-ejs==Y`), and both are exposed to Kotlin as `BuildConfig.BUNDLED_YT_DLP` and
   `BUNDLED_YT_DLP_EJS`. Renovate bumps the two together in one PR (custom regex managers, no automerge, labelled
   `needs-review`). `totum_solver_pair_test.py` fails when the gradle build stops installing exactly the catalog pins, when a
   pin is not an exact version, and (in CI, where `tools/ci/ytdlp_pins.py` installs the pins) when the pair does not accept
   each other, using the bridge's own `solver_support()`.
2. **The bundled pair runs first, always.** A cached download is considered at start only by `RescuePolicy.atStart`: it is
   dropped (deleted, not remembered) when it is not newer than the bundled yt-dlp (compared as numbers, so yt-dlp's
   `2026.12.06` equals PyPI's `2026.12.6`), when the solver it needs is unknown, or when the solver it would run with (its own
   cached wheel, else the bundled one) is not one it accepts. This is what recovers a phone already stuck on 2026.12.06: the
   new build bundles 2026.12.6, so the stuck wheel is equal, and is deleted on the first start.
3. **A rescue is wanted only on evidence.** `RescueWatch` sees every real extraction. Three DISTINCT videos failing in a row with
   an engine-fault signal (`Requested format is not available`, `challenge solver`, `unable to extract`, `nsig extraction
   failed`) and no success between records `rescue-wanted.txt` with the reason and asks the updater to fetch. A removed
   or private video, a network error and a bot check never count. A success with the bundled yt-dlp withdraws the request.
4. **Fetching a rescue** (`YtDlpUpdater.fetchRescueIfWanted`) asks PyPI nothing unless a rescue is wanted. It installs the
   newest release only if it is newer than the bundled one, not rejected before, and not already cached; it reads which solver
   that release needs out of the wheel and, when the bundled solver does not accept it, fetches exactly that `yt-dlp-ejs`
   release and verifies its version and SHA-256. If no compatible solver can be had it installs nothing. Every wheel is
   SHA-256-verified against PyPI's JSON.
5. **A rescue is kept only after a self-check.** At the next start the bridge activates it (`totum_bootstrap.activate` imports
   it and asks `solver_support(fresh=True)`; a rescue that fails that is rolled back inside the process and rejected). Then
   `RescueSelfCheck` extracts a known video (`jNQXAC9IVRw`) through the app's own gated engine and needs at least one stream
   with a URL. Proven: remembered (`proven-version.txt`) and the request withdrawn. Failed: the release is rejected for good
   and the next start uses the bundled pair. A network error or bot check is inconclusive: the rescue stays unproven and is
   checked again next start.
6. **One home for the policy (ADR 189: policy shared, adapter transport only).** The solver check is `solver_support()` in
   `totum_ytdlp.py`, the one file the Pi and the CLI copy (its answer is in `versions()` and the `warm_up` ready line). The
   decisions are pure Kotlin in `:lib:ytdlp` (`com.dewijones92.totum.ytdlp.rescue`): `YtDlpVersions`, `YtDlpSolver`
   (`requiredBy`, `accepts`), `RescuePolicy`, `RescueSignals`/`RescueTrigger`, `RescueWatch` over a `RescueLedger`, the verdict
   in `RescueSelfCheck.judge`, and `RescueWatchingEngine`, a decorator that feeds every `extract` of any `YtDlpEngine` to the
   watch. Only transport stays in `:lib:ytdlp-chaquopy`: the wheel cache (which is a `RescueLedger`), the PyPI fetch, the
   Chaquopy activation and `RescueProof` (running the check through the gated engine and keeping or rejecting the wheel).
7. **Pi and CLI use the same watch.** `RescueWatchingEngine.forSystemYtDlp` wraps the Pi's `totum serve` engine
   (`HomeDownloads`) and the CLI's (`Main`): the same three-distinct-videos trigger over an in-memory ledger, and a wanted
   rescue is a `dewidebug` line telling the operator to run `pip install --user -U 'yt-dlp[default]'`, because those engines
   run the machine's own yt-dlp and have no wheel cache to swap (the `default` extra pairs a matching `yt-dlp-ejs`; a bare
   install had the same unpaired-solver exposure, so the doctor hint says it too). Auto-upgrading the Pi is not built: it would
   be a new mechanism, not a reuse, so it is left for Dewi to decide.
8. **Every decision logs its inputs** with the `dewidebug` prefix: at start the bundled pair, the cached rescue and its
   solver, the version the rescue needs, whether it is proven, whether a rescue is wanted, and the decision with its reason;
   every failure counted toward the trigger (with the distinct videos so far); every fetch, skip, refusal and install; and
   the self-check's verdict.

9. **The pin stays on yt-dlp-ejs 0.9.0 and the V8 loader follows it.** 0.9.0's `core.min.js` no longer inlines its parser and
   code generator: it calls `require("meriyah")` / `require("astring")` and exports `jsc` as a module object whose entry
   is `jsc.default`, where 0.8.0 inlined them and exported `jsc` as a function. The unpinned build had pulled 0.9.0 under a
   V8 loader written for 0.8.0, so main's emulator job (`V8SolvesLikeNodeTest`) failed from the 6 Dec nightly with
   `Dynamic require of "meriyah" is not supported`, for the same reason the phone's solves failed. `v8_library_code` in the
   bridge now defines the `require` and `structuredClone` shims yt-dlp's own node provider defines and makes `jsc` callable
   whichever shape it has, so 0.8.x and 0.9.x scripts both load. Moving back to 0.8.0 was not an option: yt-dlp 2026.12.06
   accepts only 0.9.x.

10. **A rescue that keeps failing is withdrawn, proven or not (amendment, 2026-12-08, batch-end review).** `RescueWatch` sees the
    rescue in use too: when `rescueInUse` is set and three distinct videos fail with an engine-fault signal in a row (the
    same threshold as for the bundled yt-dlp), it calls `RescueLedger.retireRescue(version, reason)`. On the phone
    (`YtDlpUpdateCache`) that rejects the cached rescue exactly as a failed self-check does: the wheels and the proven mark
    are deleted and the release is remembered as rejected, so the next start runs the bundled pair and the fetch skips that
    release but takes a NEWER one (`fetchRescueIfWanted` is asked in the same breath, because a rescue is wanted again). Before
    this, a proven rescue that later broke only set the request, the fetch skipped it as "already cached", and the phone kept
    running it for ever. The Pi's and the CLI's in-memory ledger has no wheel cache, so `retireRescue` is false there (logged).
    The log line (`dewidebug rescue yt-dlp <v> is failing on YouTube too [N distinct video(s) in a row: [...]; bundled=...
    withdrawn=true]`) carries the inputs. Dewi's decision, 2026-12-08: a rescue "falls back to the bundled pair when it fails".
11. **The self-check checks the version before it asks YouTube.** `RescueProof.run` compared the running version with the cached
    rescue only after extracting the known video, so a start that was running the bundled yt-dlp spent one YouTube call (through
    the polite gate) on a check whose answer it then threw away. It now asks nothing unless this process really runs the
    cached rescue (`rescue self-check skipped without asking YouTube`).

## Consequences

- A phone starts on a yt-dlp that is the bundled one, or a newer, solver-compatible rescue. A rescue it has not yet proven is
  activated at start and self-checked in that same process (decision 5), so it can serve extractions for a short time before
  its verdict; it is kept only if it passes, rejected if it fails, and a proven rescue that later keeps failing is withdrawn
  (decision 10). The failure of 2026-12-06 cannot recur through this path: an incompatible download is dropped before Python
  imports it, and a compatible one that cannot extract is rejected at its first check.
- A YouTube-breaking change now reaches a phone through an app update, or (sooner) through a rescue once the bundled yt-dlp
  has visibly failed on three videos. The cost is a bad stretch of a few extractions before the rescue is wanted, and then
  one restart before it is active.
- If a rescue fails its self-check while it is running, this process keeps running it until the next start (Python cannot
  swap a module back in place); the next start uses the bundled pair.
- Old app builds already on a phone keep the "latest on every launch" updater until the app itself updates. Nothing here can
  reach them.

## Not proven

None of this has run on a phone or against live YouTube: the self-check's real extraction, the rescue fetch against PyPI,
and the Renovate config are tested against fakes and a real yt-dlp pair on the laptop only. The first report from a phone
that has a rescue wanted will say whether the trigger fires and the rescue proves; the lines to look for are
`dewidebug rescue wanted`, `dewidebug rescue fetch`, `dewidebug rescue PROVEN` and `dewidebug rescue FAILED`.

## Tests

- `YtDlpUpdaterTest` (10): nothing is asked of PyPI unless wanted (seen failing first: the old updater installed 2099.01.01
  over a working bundled yt-dlp); a rescue is fetched when wanted; a newer solver is fetched by exact version; an unavailable,
  wrong-minor or unstated solver installs nothing; a release not newer, rejected or already cached is not fetched; an
  unreachable PyPI changes nothing.
- `:lib:ytdlp` `rescue` tests: `RescuePolicyTest` (8: an incompatible or equal download is never used over a working bundled
  yt-dlp; version compare), `RescueWatchTest` (7), `RescueWatchingEngineTest` (3: any adapter is watched, answers pass
  through, the system-yt-dlp variant), `YtDlpSolverTest` (5).
- `:lib:ytdlp-chaquopy`: `RescueProofTest` (7: no YouTube call unless the cached rescue is the one running; exactly one when it
  is), `YtDlpUpdateCacheTest` (including `retireRescue`), `UpdateActivationTest`, and in `YtDlpUpdaterTest` the withdrawal end to
  end: a proven rescue failing on three distinct videos is rejected and no longer an update to activate, a newer release is then
  fetched and the failed one never again, the bundled yt-dlp failing retires nothing. `RescueWatchTest` covers the trigger
  (retired once, at the same threshold, never for the bundled yt-dlp).
- Python (in preflight): `totum_bootstrap_test.py` (13: `solver_support`, rollback of a wrong solver, an unimportable
  update, a tampered script hash) and `totum_solver_pair_test.py` (4: the pins, and the bundled solver loaded through `v8_library_code` into a bare
  node context answers the fixture player like node does; seen failing first with `Dynamic require of "meriyah"`).
