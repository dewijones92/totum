---
title: The emulator tests run in two shards, and a count proves none dropped out
kind: adr
status: accepted
updated: 2026-12-24
---

# 273. The emulator tests run in two shards, and a count proves none dropped out

- Status: Accepted
- Date: 2026-12-24
- Amends: [ADR 202](0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md) (which jobs a promotion needs)
- Extended: 24 December 2026, [the emulator is checked before the tests](#the-emulator-is-checked-before-the-tests)
- Dewi asked for quicker and less flaky checks with no gate weakened. How it is split and counted is Claude's call.

## Context

The emulator job took 30 minutes, 22 to 25 of them tests, and was the slowest check on every pull request. In run
51607123518 (24 Dec) its 938 tests came to 1,463 seconds: 1,205 in `:app`, 246 in `:core:playback`, 9 in
`:lib:ytdlp-chaquopy` and 4 in `:core:database`.

## Decision

- **Two jobs, one matrix** (`instrumented` in `ci.yml`, `fail-fast: false`). `tools/ci/instrumented-shard.sh` passes the
  test runner's own `numShards` and `shardIndex`, so each test goes to one shard by a hash of its name. A third shard is
  one more number in the matrix.
- **`:lib:ytdlp-chaquopy` runs whole, in the last shard.** It has three tests, so a shard could get none, and Gradle may
  call a module with no tests a failure.
- **A separate job counts** (`instrumented-count`, "Every instrumented test ran once"). A test in no shard would fail
  nothing. So the last shard asks the runner for every test there is (`-e log true`, which runs none of them), without
  mentioning shards, and the job compares the names with what each shard's results hold. It fails on a test that ran in no
  shard, in two, or that the list does not have, and the last shard fails if a module with instrumented tests has no test
  app on the device. It runs only after both shards pass: a failed shard may have stopped early, and is red already.
- **Each shard's latest attempt counts.** A shard that is run again leaves two sets of reports. Under one name the
  download took the wrong one (run 51636172523, 24 Dec 2026: "471 test(s) ran in no shard"), because it calls the highest
  ID the newest, and GitHub gave the first attempt the higher one. So the attempt is in the name, the count takes the
  latest of each shard, and never an earlier one in its place. `overwrite: true` would have thrown away the logs of the
  failure, and `upload-artifact` goes on in silence when that delete fails.
- **A promotion needs both shards and the count.** The job is still called `instrumented`, whose result is a success only
  when every shard's is, and `promote` needs `instrumented-count` too.
- **What there must be one of stays one.** The live YouTube phase (nightly and by hand) runs in the first shard only. Each
  shard uploads its own reports (`instrumented-reports-<shard>-attempt-<attempt>`) and its own evidence, so the
  50-picture limit holds for each, and a claimed picture may be in either.

## The emulator is checked before the tests

Three shards failed on the evening of 24 Dec 2026, each on a pull request whose change had nothing to do with it:

- **#124, shard 2 (run 51634610572): no internet.** Wi-Fi had no IPv4 address, no DHCP answer was logged and Android's
  own check of the internet failed. That was so 3 minutes before the first test that switches Wi-Fi off, which got the
  blame. 15 tests failed, 12 of them after 85 to 168 s of asking for a network: 23 minutes between them.
- **#117, shard 2 (run 51634016885): the focus was elsewhere.** Every keyboard focus line in the shard's log names
  `com.android.settings` and none names Totum, so an Android Settings window most likely had it from the start. The one
  test that presses Back then failed.
- **#122, shard 1 (run 51636172523): the video had stopped before the phone was turned.** Neither the picture nor the
  sound decoder logged any output in the two rotation tests, while the test that failed blamed the turn. Why both
  stopped is not known.
- **#118, shard 2 (run 51644132474, on main): Wi-Fi was broken, behind working mobile data.** Android's check of the
  Wi-Fi failed at the start and it never came back. The test that leaves Wi-Fi for 6 s was on mobile data all along.

The device logs of 13 shards of that day were read. In 4 Wi-Fi had failed that check from the start: #124's, #118's, and
two that passed (runs 51642028090 and 51641561010), where the test that leaves Wi-Fi was satisfied without leaving it. In
the other 9 Wi-Fi came back each time it was switched off.

So:

- **`tools/ci/emulator-ready.py` runs before any test, on each shard.** It sets the emulator up (what the workflow's own
  lines did), then waits for two things: internet over Wi-Fi that Android itself has checked (60 s at most), and the home screen in
  front (20 s at most). A good emulator goes on as soon as both are there. Metered internet is mobile data, and not
  enough.
- **One repair for each, never a second.** Without internet the emulator is stopped and started again (a start takes
  about 35 s): in #124 switching Wi-Fi off and on again, many times, did not help. With something else in front, Home is
  pressed.
- **If that does not help, the job stops, red**, before a test has run, as "The emulator is at fault, not this change",
  with the network or the window named. It is not passed over: a shard that tests nothing must not look green.
- **An answer it cannot read is not a broken emulator.** Both facts come from the text of `dumpsys`, whose form may
  change. Then it warns, "Emulator not checked", keeps the text in the reports, and the tests run.
- **`exsurge.yml` runs the same check** in place of its own copy of the set-up lines. It turns heads-up notifications on
  again after it, because notifications are what its tests are about.
- **It says how long each part took** on its line "ready after". In its first run without a repair (51648650080) it took
  14.3 and 15.3 s, more than the few seconds hoped for, and nothing said on what.
- **Every repair is counted**: a warning called "Emulator repaired" on the run, and a line in the job summary. The log of
  the start is kept in the reports as `build/ci-logs/logcat-start.txt`; it used to be thrown away.
- **A test about leaving Wi-Fi starts on Wi-Fi** (`DeviceRadios.goOntoWifi`), or fails with the name of the network the
  device is on. `goOnline` is content with mobile data, which is right for a test that only needs a network.
- **`DeviceRadios` waits for a dead network once.** When every attempt to get it back has failed, later tests look once
  and fail with that reason, instead of waiting for it each time. One that comes back late is waited for as usual again.
- **A test's own player is watched** (`WatchedPlayer`): a player error fails the test, and a missing first frame says the
  player's state, position, buffered time, decoder and error.
- **No test is run again and no wait is longer.** The check is of the emulator, never of a test.

`turningThePhoneBeforeTheFirstFrameStillShowsThePicture` answers the question #122 raised, whether a phone turned at the
very start of a video can be left without a picture: it holds the clip's frames back until the phone has been turned.

## Consequences

- The first run's shards took 19.6 and 17.5 minutes, side by side, against a median of 29.7 for the one job. That is about 7
  more minutes of machine time, and one more of the account's 20 job slots, for each run.
- A test now has other neighbours before it than it had. One that only passed because of what ran before it can start to
  fail; that is a fault in the test, and `LeavesTheAppAsItFound` is there to prevent it.
- Branch protection is unchanged: the emulator job was never a required check.

## Checked, and not yet

The first run on GitHub (51621535116, 24 Dec 2026, #119) ran 470 and 462 tests, 932 in all: the names in the runner's own
list, each once. The old single job had run the same tests on another branch that day, apart from those only one of the
two branches has.

Both repairs were seen on real emulators, broken on purpose by a temporary commit (run 51644184006, 24 Dec 2026, #125).
With all its traffic dropped, one shard's emulator was started again, and the check took 97.5 s with that. With Settings
in front on the other, Home was pressed, and it took 25.4 s. All 939 tests then ran, each once, and none failed. That
version still took any internet, and after its restart went on over mobile data before Wi-Fi was up.

Not seen yet:

- The count after a shard was run again, since the attempt is in the name. Its tests cover it.
- The emulator download trying again after a real corrupt download. Its script has tests against a stand-in.
- `exsurge.yml` with this check. It runs on main when its area changes, and by hand.
- A restart curing Wi-Fi that was broken from the start by itself, as in the 4 shards above. If a second start is no
  luckier than the first, one repair leaves about 1 shard in 10 stopped. The "Emulator repaired" warnings will tell.
