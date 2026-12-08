---
title: YouTube's JS challenge is solved in Android's V8, with the player kept loaded
kind: adr
status: accepted
updated: 2026-12-08
---

# 12. YouTube's JS challenge is solved in Android's V8, with the player kept loaded

- Status: Accepted
- Date: 2026-10-06

## Context

After [ADR 11](0011-make-switching-to-video-fast.md), "Play once" took 4.6 s on Dewi's Pixel 7, and
the largest single step was yt-dlp's JS challenge solve. yt-dlp runs it in QuickJS as a new process
per solve, and each run parses a 3–4 MB script. Measured on the Pixel 7: 1.07 s with the preprocessed
player, 7.9 s for a new player build. A spike with `androidx.javascriptengine` (the phone's WebView V8,
in its own sandbox process) measured 525 ms to connect, 15–80 ms per solve with the player kept loaded
in the isolate, and 1.6–2.0 s for a new build. Its answers matched node's. Dewi: "yes crack on".

## Decision

1. **A yt-dlp challenge provider, `AndroidV8`, runs the solve in V8.** It subclasses yt-dlp's
   `EJSBaseJCP`, so it uses the same solver scripts and the same preprocessed-player disk cache. Its
   preference (900) is above QuickJS (850). It is registered only when Kotlin hands the bridge a
   runtime (`configure_v8_solver`). If V8 is missing or fails, yt-dlp's director falls back to QuickJS
   on its own.
2. **The isolate keeps the solver library and the two newest preprocessed players.** A solve for a
   kept build evaluates only the call. A new build is solved in full and its preprocessed player kept.
   The disk cache is still written, for QuickJS and for the next launch.
3. **Python passes the parts, not a script.** The plan was to split yt-dlp's generated script in
   Kotlin. Overriding `_real_bulk_solve` hands over the library, the player and the requests
   separately, so nothing depends on how yt-dlp formats that script.
4. **Warm-up preloads it.** The 10 s warm-up connects the sandbox, loads the library and keeps the two
   newest cached players, so the first tap after launch solves from memory.
5. **Any failure resets the isolate** (library and players forgotten) and is reported to yt-dlp as a
   provider error, so that solve falls back to QuickJS. A dead sandbox, for example after a WebView
   update, is dropped and reconnected on the next solve. On memory trim at `TRIM_MEMORY_BACKGROUND` or
   above, the isolate and the sandbox are closed.
6. **A WebView that cannot pass a multi-megabyte script** (`JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT`)
   turns V8 off for the session.

## Consequences

- ~30–60 MB more memory while the app runs (V8 holding the library and two players), released on
  memory trim.
- `androidx.javascriptengine` is added (~0.3 MB). V8 itself is the phone's WebView.
- yt-dlp's private `EJSBaseJCP` internals (`_lib_script`, `_core_script`, `_get_player`, the cache
  section) are now used. A self-updated yt-dlp that changes them makes registration or a solve fail,
  and QuickJS takes over. `totum_v8_provider_test.py` runs against real yt-dlp in CI.
- Diagnostics: `v8 sandbox connected in Nms`, `v8 kept|preprocessed|raw solve … in Nms`, `v8 isolate
  reset (…): reason`, vitals `v8.solves.*`, `v8.failures`, `v8.lastFailure` and `v8.state`. The
  `extract steps` line says `v8 on|off` and shows the solve as a `[jsc:AndroidV8]` step.
- Tests: `V8ChallengeRuntimeTest` runs the generated JS in node; `V8SolvesLikeNodeTest` solves a real
  player (fixture `player-1f293754.js.gz`) in the device's V8 and compares the answers with node's.

## Amended 2026-11-28: the signed-in solve runs the TV player of the build, and says who answered

Dewi's report `20261128T065701-55c88d11` (Pixel 7, 0.1.984): "playing that last two videos took absolutely ages to
start". Both starts took 17 to 18 s, and both show the same chain: the signed-in TV client's `n` solve ended in
`v8 isolate reset … EvaluationFailedException: Uncaught TypeError: a.addOnDisposeCallback is not a function`, the
solve took 7.4 to 8.2 s (V8, then QuickJS) and answered `solved 0/2`, the resolver dropped the signed-in answer, and a
full anonymous yt-dlp extraction (8.1 to 9.4 s) did the job instead. The brief that started this work read it as a
second player clashing with the one kept in the isolate, and proposed resetting and retrying on a fresh isolate. **That
reading was wrong, and no retry was added.**

### What it was, with the evidence

1. **The failure is a property of one player script, not of the isolate.** With the same solver library
   (yt-dlp-ejs 0.8.0), in a fresh `node` process holding nothing else (`vm.runInThisContext`, the way `NodeIsolate`
   evaluates), the web `base.js` of build `b485e332` throws the same TypeError on its own. So does the web `base.js` of
   `05a4ffc0` and `2e38c6fe`. The TV script of each of those builds, and the web script of every older build tried
   (`6b3d0364`, `fad7e4e9`, `3c73c103`, `8cd7dd12`, `a5c2aafe`, `7f755914`, `024de84d`), solve. A retry on a fresh
   isolate would fail identically and cost another solve; a failure of the isolate's own (a dead sandbox) is still
   handled by item 5 above.
2. **Mechanism** (found upstream, [yt-dlp/ejs#79](https://github.com/yt-dlp/ejs/issues/79), and confirmed here by the
   stack: `g.X` at player line 4345 called from `new QD` at 20769): the solver's `modifyPlayer()` drops every top-level
   statement that is not an assignment or a literal, including the player's inheritance calls `g.z(Sub, Base)`. Those
   builds also keep a top-level `var x = new Sub`, which then runs on a class that never inherited
   `addOnDisposeCallback` from its base. The solver library never contains that name (`grep` over `lib.min.js` and
   `core.min.js`: 0 hits); the players do (36 to 53 hits).
3. **The trigger is YouTube's new player builds, not our code and not the solver library.**

   | Evidence | Reading |
   |---|---|
   | `v8 isolate reset` / `addOnDisposeCallback` per day in the phone reports: 0 from 11 to 22 Nov; 23 Nov 2 / 4; 24 Nov 1 / 2; 25 Nov 14 / 28; 27 Nov 11 / 22; 28 Nov 2 / 2 | it started on 23 Nov |
   | app version 0.1.944 on every day from 20 to 27 Nov | our code did not change |
   | solver library hash `2d0f5625327fb783` in every report from 15 to 28 Nov (`v8 load library …`, `library=…`) | the library did not change |
   | yt-dlp-ejs on PyPI: 0.8.0 released 17 Mar 2026, nothing since; yt-dlp 2026.10.26 and 2026.11.23 both pin `==0.8.0` | no library release near 23 Nov |
   | player builds in the reports by day: `05a4ffc0` first seen 23 Nov, `2e38c6fe` 24 Nov, `b485e332` 28 Nov | the failing builds arrive with the failures |

   So of the two candidates it is the player, and the self-updating wheel did not cause it. A 48-hour hold on new
   yt-dlp wheels would not have shielded us, and it points the wrong way: the wheel that fixed this (yt-dlp 2026.11.23,
   published 23 Nov 23:50 UTC) is the one a hold delays, and the library never moved. There is nothing to pin either:
   yt-dlp already pins the library (`yt-dlp-ejs==0.8.0`) and it is constant. What the phone can usefully do is say when a
   solver cannot run a script, which is decision 3.
4. **Why the signed-in path hit it and yt-dlp's extraction did not.** `HttpSignatureTimestampSource.playerScriptUrl()`
   returned the web `base.js` ("the one proven to carry a solvable `n`", 2026-08-01). yt-dlp 2026.11.23 changed
   `_DEFAULT_PLAYER_JS_VARIANT` from `main` to `tv` (the answer to yt-dlp#18123), so in the same report its anonymous
   extraction solved `b485e332/tv-player-ias.js` in 245 ms and 212 ms in a fresh isolate. The signed-in solve and the
   extraction were solving different scripts of one build.
5. **The two scripts of a build answer identically.** `n` for `024de84d` and `7f755914` (web against TV), and for
   `05a4ffc0` against `b485e332` (TV only, since the web ones fail); signatures for `024de84d` and `7f755914`. Same
   challenge, same answer.
6. **Where the 7 to 8 s went.** A V8 attempt of 1.5 to 2.2 s (the log's first line of the solve to the isolate reset: a
   raw solve of a 3 MB script), then QuickJS parsing the same 3 MB script for about 6 s and answering `solved 0/2`. QuickJS runs the same preprocessed
   code, so it fails where node does: it could not have rescued the solve.

### Decision

1. **The signed-in TV client's `n` and signature challenges are solved against the TV player script of the build first,
   then the web `base.js` of the same build for whatever is left** (`HttpSignatureTimestampSource.playerScriptUrls()`,
   `solveAcrossScripts`). The TV script is the signed-in client's own, is yt-dlp's default since 2026.11.23, and answers
   identically. The web script stays as the fallback: a build whose TV script one day cannot be run still gets a second
   try. `playerScriptUrl()` now returns the TV script, which is what the Pi's `PlayerWarmer` warms.
2. **No retry on a fresh isolate.** The failure is deterministic per script (evidence 1), so a retry spends a solve to
   learn nothing. The V8 runtime (reset on any failure, QuickJS as the fall-through) is unchanged.
3. **Every solve says who answered and how long each solver took.** The bridge records each provider's attempt
   (`provider`, `requests`, `solved`, `ms`, `error`) for a `solve_n` or `solve_sig`, and `parseSolvedN`, which every
   engine passes through, logs one line: `dewidebug solvers: AndroidV8 solved 0 of 1 request(s) in 1580ms (v8 failed: …)
   -> QuickJS solved 0 of 1 request(s) in 6021ms (…); nobody answered` (a warning when nobody answered, otherwise
   `…; answered by AndroidV8`). Beside it: `dewidebug solving n parameter(s): b485e332/tv-player-ias.js answered 2 of 2 in
   245ms`, and when a script leaves challenges over, `… left 2 of 2 unsolved, trying b485e332/base.js` and `… still
   unsolved after 2 script(s): …`.
4. A cancelled solve is now cancelled, not turned into "nothing solved" (`runCatching` swallowed
   `CancellationException`).

### The Pi

The same fault applied to the Pi **by construction**: `HomeDownloads` builds the same `SignedInTvPlayer` and
`solvingChallenges` over `ProcessYtDlpEngine`, whose `solve_n` runs the same bridge with yt-dlp's node provider and the
same ejs 0.8.0, against the same web `base.js` URL, and its `PlayerWarmer` warmed that URL. It is not seen in the Pi's
logs: `totum-fetch` had restarted at 06:31 on 28 Nov and its log held nothing to search. Its engine uses yt-dlp's own
solver and not V8, so the isolate-clash reading could never have applied to it, and the fix reaches it through the
shared `:core:video` code and the warmer.

### Timings

| | before | after |
|---|---|---|
| the signed-in `n` solve, report 20261128T065701 (Pixel 7) | 8209 ms and 7395 ms, `solved 0/2` | the same TV script in a fresh isolate: 245 ms and 212 ms (the extraction's own solves in that report); kept in the isolate: 21 ms and 35 ms |
| the resolve | 18248 ms and 17125 ms (the solve, then a full extraction of 8136 ms and 9364 ms) | the extraction is not needed: the signed-in answer is taken |
| laptop, node, two other players already loaded (`024de84d`, `7f755914`) | the web script of `b485e332` throws after 336 ms and the solve is lost | the TV script of `b485e332`: 340 ms as a first (raw) solve, 78 ms once kept |

**Not measured on a phone after the change.** The "after" column is the same script's times from the same report and
from node. The first solve of a build the phone has never preprocessed is a raw solve, 1.6 to 2.0 s in the spike above, so
"under a second" holds for a build the warm-up or an extraction has already preprocessed, and not for the very first
solve of a brand-new build.

### Tests

`TheSignedInSolveStartsWithTheTvPlayerTest` (`:core:video`; seen failing against the old code with `the TV script solved
it, so the format is playable: null` and `expected:<[…tv-player-ias.js, …base.js]> but was:<[…base.js]>`),
`SolveAcrossScriptsTest` and `HttpSignatureTimestampSourceTest` (`:lib:innertube`), `EverySolveNamesWhoAnsweredTest`
(`:lib:ytdlp`; seen failing: no line named the solvers) and `SolverScriptsTest` in `totum_engine_policy_test.py` (real
yt-dlp and node; fixture `player-b485e332-tv.js.gz`, the TV script of a build whose web script the solver cannot run; seen
failing against the old bridge with `KeyError: 'solvers'`).

### Upstream

Already reported and closed: [yt-dlp/ejs#79](https://github.com/yt-dlp/ejs/issues/79) (the cause, with a proposed fix: keep
top-level inheritance calls) and [yt-dlp/yt-dlp#18123](https://github.com/yt-dlp/yt-dlp/issues/18123) (fixed in 2026.11.23
by making the TV variant the default). Nothing for us to file. ejs 0.8.0 on PyPI still has the bug, which is why the web
script stays only as a fallback.

### Reproducing it

Download the scripts (`https://www.youtube.com/s/player/<build>/player_ias.vflset/en_US/base.js` and
`…/tv-player-ias.vflset/tv-player-ias.js`), take `yt_dlp_ejs/yt/solver/lib.min.js` and `core.min.js` from the wheel, and in
node run `vm.runInThisContext(lib + "\nObject.assign(globalThis, lib);\n" + core)`, then `jsc({type: "player", player,
requests: [{type: "n", challenges: ["JbsW7nF_4hNj0Z4ki"]}]})` for each script, each in a fresh process.

## Amended 2026-12-08: the solver library is pinned beside yt-dlp, and a downloaded yt-dlp is a rescue only

yt-dlp accepts exactly one solver library version (major.minor of `vendor.VERSION`, and the SHA3-512 of both scripts). The build
now pins `yt-dlp` and `yt-dlp-ejs` together, and a yt-dlp downloaded at runtime is used only as a proven rescue whose solver is
accepted, so the "self-updated yt-dlp that changes them" case above can no longer leave a phone with a pair that cannot solve.
See [ADR 216](0216-the-bundled-yt-dlp-and-solver-run-first-a-downloaded-yt-dlp-is-a-proven-rescue.md). yt-dlp-ejs 0.9.0 also
changed the scripts' shape (it `require`s meriyah and astring and exports `jsc.default`), so the load line in "Reproducing it"
now needs the `require` shim that `v8_library_code` in the bridge adds; ADR 216 decision 9 has the detail.
