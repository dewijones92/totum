---
title: The emulator tests run in two shards, and a count proves none dropped out
kind: adr
status: accepted
updated: 2026-12-30
---

# 273. The emulator tests run in two shards, and a count proves none dropped out

- Status: Accepted
- Date: 2026-12-24
- Amends: [ADR 202](0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md) (which jobs a promotion needs)
- Extended: 24 December 2026, [the emulator is checked before the tests](#the-emulator-is-checked-before-the-tests)
- Extended: 25 December 2026, [an emulator that is lost during the tests](#an-emulator-that-is-lost-during-the-tests)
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

- **#124, shard 2 (run 51634610572): no internet.** Android's own check of the internet failed, and by the end Wi-Fi had
  no IPv4 address. The log that was kept shows no DHCP answer, but it does not reach back to the start of the emulator,
  so it cannot say whether there had been one. That was so 3 minutes before the first test that switches Wi-Fi off, which got the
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
  lines did), then waits for three things: internet over Wi-Fi that Android itself has checked (60 s at most), mobile
  data behind it that Android has checked too (60 s at most), and the home screen in front (20 s at most). All three get
  ready at the same time, and a good emulator goes on as soon as the last is there. Metered internet is mobile data, and
  does not count as Wi-Fi.
- **One repair for each, never a second.** With no network at all the emulator is stopped and started again (a start
  takes about 35 s): in #124 switching Wi-Fi off and on again, many times, did not help. When Wi-Fi was joined and does
  not work, or mobile data stands in for it,
  [Wi-Fi is forgotten and joined anew](#wi-fi-that-is-broken-from-the-start). Without mobile data,
  [airplane mode is switched on and off](#mobile-data-that-never-connects). With something else in front, Home is pressed.
- **An app that does not respond is stopped first, when it is one of the emulator's own.** In 3 of 63 fresh emulators (run
  51710345294) Android's "Application Not Responding" window was in front. Home sent the launcher's away twice, and left
  the one of `com.google.android.googlesdksetup`, which stopped the job. Any other app in that window, ours above all, is
  a fault to be seen: it is not closed, and the job stops with its name. The window names a process, and a few of the
  image's have a name that is no app's (`android.process.acore`): then Home is pressed and nothing is stopped. Seen to work 6 of 6 times on a launcher that was
  frozen on purpose (run 51717616461), and not yet on `googlesdksetup`.
- **If that does not help, the job stops, red**, before a test has run, as "The emulator is at fault, not this change",
  with the network or the window named. It is not passed over: a shard that tests nothing must not look green.
- **An answer it cannot read is not a broken emulator.** All three facts come from the text of `dumpsys`, whose form may
  change. Then it warns, "Emulator not checked", keeps the text in the reports, and the tests run.
- **`exsurge.yml` runs the same check** in place of its own copy of the set-up lines. It turns heads-up notifications on
  again after it, because notifications are what its tests are about.
- **It says how long each part took** on its line "ready after". In its first run without a repair (51648650080) it took
  14.3 and 15.3 s, more than the few seconds hoped for, and nothing said on what.
- **Every repair is counted**: a warning called "Emulator repaired" on the run, and a line in the job summary. The log of
  the start is kept in the reports as `build/ci-logs/logcat-start.txt`; it used to be thrown away. A repair or a stop
  also keeps what Android says of its networks, Wi-Fi, routes, SIM and windows, and the radio's own log, before and
  after. The reports are public: the emulator was made for the job, and none of our apps, accounts or secrets are on it
  yet.
- **A test about leaving Wi-Fi starts on Wi-Fi** (`DeviceRadios.goOntoWifi`), or fails with the name of the network the
  device is on. `goOnline` is content with mobile data, which is right for a test that only needs a network.
- **A test that streams on mobile data asks for it first** (`DeviceRadios.haveMobileDataReady`, 2026-12-25): it must reach
  the internet while Wi-Fi is still up. It is waited for once, 25 s at most, and the test fails by name without it.
- **`DeviceRadios` waits for a dead network once.** When every attempt to get it back has failed, later tests look once
  and fail with that reason, instead of waiting for it each time. One that comes back late is waited for as usual again.
- **The radios' commands wait for each other** (`DeviceRadios.switch`, 2026-12-25). In shard 2 of #137 (run 51741005972)
  mobile data took over when Wi-Fi went and stayed for all of the 15 s that `goOffline` waits. `goOnline` had started its
  commands without waiting for them and `goOffline` its own right after, and the two for Wi-Fi arrived 0.1 s apart,
  against 0.2 to 0.4 s in four healthy runs. That the two for mobile data arrived the wrong way round is likely and not
  proven: the phone does not log them. Mobile data now goes first, and `goOffline` fails by itself, with the name of the
  network that is still there.
- **A test's own player is watched** (`WatchedPlayer`): a player error fails the test, and a missing first frame says the
  player's state, position, buffered time, decoder and error.
- **No test is run again and no wait is longer.** The check is of the emulator, never of a test.

`turningThePhoneBeforeTheFirstFrameStillShowsThePicture` answers the question #122 raised, whether a phone turned at the
very start of a video can be left without a picture: it holds the clip's frames back until the phone has been turned.

## Wi-Fi that is broken from the start

#126's shard 1 (run 51657322732, 24 Dec 2026) was the first such emulator whose log was kept from its start, and its next
run's shard 1 (51661087438) the second. Both were started again, that did not help, and the jobs stopped after two and a
half minutes.

What the logs show, the same in both:

- **First start: Wi-Fi was joined and got its address, and then had no default route.** The address was on `wlan0`
  0.4 and 0.85 s before Android's own DHCP client asked for one, and Android had begun to set the network up with it. When that
  client then set the same address again, `netd` said `Error adding route 0.0.0.0/0 -> 10.0.2.2 wlan0 to table 1016:
  Network is unreachable`, and nothing got out over Wi-Fi. No healthy start that was compared has that line.
- **Second start: Android never tried to join the network.** The four emulators above whose Wi-Fi was
  broken from the start never joined again either, after 7 to 45 times of switching Wi-Fi on.

What real emulators then showed, broken on purpose by a temporary commit (runs 51659952557,
51660938362 and 51661964352, 24 Dec 2026):

- **Without a default route, Android gives up on the network and saves that.** With the route taken away as Wi-Fi was
  joined, `dumpsys wifi` said `NETWORK_SELECTION_DISABLED_NO_INTERNET_PERMANENT`, as Android's source (`ClientModeImpl`)
  has it for a network that never had internet.
- **It then never joins that network by itself**: 0 times in the 60 s after a restart that kept the phone's data, and 0
  after switching Wi-Fi off and on 3 times. That is what the second start above and the four older emulators looked like,
  but their logs do not name the mark, so that it was the same there is likely and not proven.
- **So a restart is the wrong repair for Wi-Fi that had no internet.** One of these emulators had no mobile data yet, so
  the first version of this repair took it for one with no internet at all and started it again. It came back with the
  mark, stayed off Wi-Fi, and the job stopped. Which repair is done now depends on whether there is a network at all.
- **Forgetting the network and joining it anew cured both states**, in 7 of 7 tries, within seconds, one of them without
  mobile data. The check took 69.5 to 71.3 s, 60 s of it the usual wait before a repair.

What is suspected, and no more:

- **The early address came from the emulator image's own DHCP client** (`dhcpclient_wifi`), which runs beside Android's.
  No line of the log names it, and starting it from 1 s before to 2.75 s after joining, 16 times, never cost Wi-Fi its
  default route. So stopping it is a precaution, and what makes a first start go wrong is not known.

So for broken Wi-Fi the repair is no longer a restart. The image's DHCP client is stopped, the saved network is forgotten
and joined anew, and the same check decides. It happens only on the emulator the job made itself (`test`): on any other,
such as the signed-in one, the saved networks are left alone and the job stops. `adb` has root for one step of it, and the
job stops if it does not give that up.

### Wi-Fi that is gone for a moment

#159's shard 2 (run 51834995695, 25 Dec 2026) stopped before any test, and the check itself had made it worse:

- **Android cut its own Wi-Fi, once, just after it had worked.** It learned the country from the SIM after Wi-Fi was up
  ("Disconnect wifi to force update"), 0.9 s after its check of the internet had passed. None of 50 other starts whose
  logs were kept has that line.
- **The check looked twice, and the second look alone decided.** The first ended the wait after 6 s, the second said "no
  network at all", and the emulator was started again with 54 of the 60 s unused.
- **That restart lost the Wi-Fi for good.** The network had been saved 8 s before, and Android writes that down some 10 s
  later. The new start had no saved network at all, so it stayed on mobile data and the job stopped, red.

So a good look with a bad one right after it is waited out within the same 60 s, and only two good looks in a row are
fine. Wi-Fi that stays gone is repaired once after that minute, as before, and by then the network is written down. That
Wi-Fi comes back by itself after such a cut is likely and not seen: the emulator was stopped within 3 s of it. If it comes
back without internet, or mobile data stands in, joining it anew is the repair.

## Mobile data that never connects

On 25 Dec 2026 two emulators had no mobile data, within about three hours: #110's (run 51695368961) and #132's (run
51702242570). The one test that streams on it failed. In #132 `DeviceRadios.haveMobileDataReady` had waited for it three
times 25 s, switching it off and on in between, and it did not come.

118 fresh emulators were then started on eight of GitHub's machines (run 51706556947). **8 had no mobile data**, which is
the fault itself and not an imitation.

- **No mobile network was ever made**, so there is no address, route or DNS to look at. The SIM was loaded and
  the phone registered with its network, and still Android refused: `DATA_CONFIG_NOT_READY DEFAULT_DATA_UNSELECTED`.
- **No SIM was ever chosen for mobile data.** `MultiSimSettingController` chooses it once it has been told that the
  SIM's settings are loaded. In all 8 it was never told, and said so to the end: `Carrier config subId 1 is not loaded`.
- **It is not told when Android finishes starting while those settings load.** `BOOT_COMPLETED` has
  `CarrierConfigLoader` load them once more, as "System unlocked", and what is loaded for that reason is not passed on,
  because the loader takes it to have been passed on before (`mFromSystemUnlocked` in `broadcastConfigChangedIntent`,
  Android 15's source). In all 8 the log has `EVENT_SYSTEM_UNLOCKED` between the SIM being loaded and the one
  announcement of its settings. Of the 10 other starts whose logs were kept, 9 do not have it there, and in the tenth the
  settings were announced twice: the first announcement was kept back, and the second got through.
- **That #110's and #132's were the same is likely, not proven.** They too never made a mobile network, but their kept
  logs end before that moment.
- **Switching mobile data off and on cured none of the 8**, and nor did telling the emulated modem that it is at home.
  **Airplane mode on and off cured all 8**, in 6.1 to 8.6 s: it takes the SIM away, so its settings are loaded and
  announced again.

So that is the repair. Airplane mode goes off again as soon as Android says the SIM is away, and is never left on. It takes
Wi-Fi away as well, so after it both networks must be back, or the job stops. Like the repair of Wi-Fi, it is done only
on the emulator the job made.

The check itself then ran on 81 more fresh emulators (run 51710345294):

- **Of the 63 left as they were, 2 had the fault, and the repair cured both**: airplane mode took 1.1 s, and both networks
  were back 5.2 and 5.4 s later. They still were 15 s after that.
- **An emulator the repair cannot help stops the job, by name**: 12 of 12 in which "no SIM for mobile data" was set by
  hand. Android takes that for a choice and leaves it alone, so it looks like the fault and is not it.
- **A healthy emulator waits 7 s longer than for Wi-Fi** (median; 21 s at most), and the whole check takes 19 s (at most 36).

**Then the cause was made to happen**, which made the fault happen. During a real start, the app that hands out the SIM's
settings was held still until Android had finished starting:

| Run | Held still | Had the fault | Cured | Not held still | Had the fault |
|---|---|---|---|---|---|
| 51716466689 | 16 | 15 | 14 | 8 | 0 |
| 51719088104 | 19 | 18 | 18 | 3 | 0 |

The one that was not cured stopped the job: adb was offline for a moment, and the command for airplane mode was lost. So
the second run, and the script since, sends it until Android says that airplane mode is on, and off again.

**Since then the repair does not wait for a clock but for the sign** (25 Dec 2026). Mobile data was missing on 10 of the
first 60 emulators on main, and each cost the full 60 s before its repair. Android's log says much sooner that it will not
come: `CarrierConfigLoader` logs that it announced the SIM's settings, and `MultiSimSettingController` never logs that it
heard. Read against the start logs that were kept of 66 emulators, natural faults, faults made on purpose and healthy starts:

| What Android said of mobile data | Starts | Announced and not heard | Heard after |
|---|---|---|---|
| Missing | 29 | 29 (34 to 106 s of silence, to the end of the log) | never |
| There, or not kept from a start that went well | 29 | 0 | 0.1 to 2.8 s |

The log of the other 8 ends before the announcement, or within 0.1 s of it.

- **The repair starts once the announcement has gone unheard for 10 s**, three times the slowest healthy start (3.3 s, below).
  In the three faults of 25 Dec that is after 10 to 18 s instead of 60.
- **Without the sign the wait stays 60 s.** A shorter one for all would have been wrong: healthy starts on main took up to
  12.3 s, but up to 21 s in the 118 above, and a start on a slow machine is not a fault.
- **If the sign is ever wrong**, a healthy emulator loses its networks for about 6 s, and both are checked again before any
  test. Nothing is hidden by it: the repair is counted as before.
- **Every start says which it was**, in the line "mobile data is …; the SIM: …". A healthy start that was heard after more
  than 5 s says that the 10 s are too tight. A repair after 60 s says that there is a second cause.
- **The cause itself is in Android 15** and cannot be switched off from outside. Android 16's source has a correction at that
  very place (`mNeedNotifyCallback`, behind the flag `carrierConfigChangedCallbackFix`), so an emulator of level 36 may not
  have the fault. Not tried: it would change which Android every test runs on.

Then the script ran on 20 fresh emulators (run 51792966386, 25 Dec 2026):

| Starts | Had the fault | Repaired | After | Both networks back |
|---|---|---|---|---|
| 9, with the settings app held still as above | 8 | those 8 | 10.8 to 12.6 s | 5.4 to 9.3 s later |
| 7 left alone | 3 | those 3 | 14.8 to 17.2 s | 5.4 to 5.5 s later |
| 4 left alone, on a machine kept busy | 0 | 0 | | |

The 9 healthy ones were heard after 0.0 to 1.8 s and left alone. Two of them had waited 20.2 and 22.3 s for mobile data,
which a limit of 20 s would have taken for the fault. After each repair both networks were still there 15 s later.

**Whether those 3 had the fault their own runs cannot say**, because the repair hides what would have come by itself. Their
logs have its mark: Android finished starting between the SIM being loaded and its one announcement. So it was looked for
where nothing was repaired early, among starts that were left alone:

- **A control without the early repair** (run 51794612621): 25 starts, of which 1 had the sign. It had no mobile data for the
  full 60 s. The other 24 were heard after 0.2 to 3.3 s.
- **The logs kept before**: 13 had the sign, 5 in CI runs and 8 in the first trial, and none got mobile data by itself in
  the 34 to 60 s that were logged after the announcement. Most were kept because they had the fault, so one that came back
  late could be missing there. In the control every start counts.

`DeviceRadios` no longer switches mobile data off and on, because that cures nothing. It has no airplane mode of its own:
the fault needs the SIM to be loaded anew, which no test does, so a test cannot bring it back.

## An emulator that is lost during the tests

On 25 Dec 2026 adb lost shard 1's emulator of #137 (run 51732581484) 29 s into the `:app` tests, after 21 of 440. The
job said "Test failed with status -1" about `aLogcatTailBiggerThanAPipeStillReachesTheReport`, which #137 does not touch,
and `adb: device offline`. The emulator program still answered its console. Why adb lost it could not be told, because
the job ended a second later and nothing had been kept. None of the 51 failed emulator jobs in the 400 CI runs before it
had this.

So:

- **After a shard's first failure `tools/ci/emulator-lost.py` looks whether adb still has the emulator the tests began
  with.** It is a lost one only if adb does not reach it at that moment, or Android's kernel or adb's service in it is
  another one than just before the tests (`emulator-lost.py before` writes them down, and the process of `system_server`).
- **Then the job says "adb lost the emulator while … was running"**, or that the running test is not known, with how many
  tests had finished, whether the emulator came back within 30 s, and which parts of it had restarted. It does not say
  who is at fault, because that is not known from this.
- **It keeps what can explain it** in `build/ci-logs/emulator-lost/`: all of Android's logs, the kernel's, adb's own log,
  and the memory, disk, load and biggest processes of the computer. The reports are public, so no environment and no
  command line of a process is in them.
- **Of Android's log only the newest 60,000 lines are asked for.** `logcat` prints the oldest first, so a whole log that is
  cut off after 15 s would lose its end, which is the part that counts.
- **`exsurge.yml` does the same** before and after its own Gradle line.
- **It changes no result and runs nothing again.** A test that takes the emulator down must stay red. Every question to
  adb has a limit, the whole look takes a minute at most, and the shell stops it after 70 s.
- **An ordinary failure keeps its message**, and costs a few questions to adb. A crash of our own process is one.

A trial on a real emulator (run 51735567553, 25 Dec 2026), on a temporary branch:

- **Killing adb's service in Android gave the same failure as #137's**: "Test failed with status -1" on the test that was
  running, a run that "failed to complete", and `adb: device offline` when Gradle took the app off, all within a second.
  So in #137 that service, or the link to it, most likely went away. What made it go is not known.
- **The new message was right about it**: the running test by name, back after 1 s, adb's service restarted and Android's
  kernel not. `kernel.txt` had `Service 'adbd' (pid 437) received signal 9`, and `adb-server.txt` had
  `connection terminated: read failed`.
- **The test that was running in #137 was not shown to be the cause.** It writes 900 long log lines at once, and #137's log
  ends just as they were due. Run 215 times in a row, it never cost the link. That does not rule out a fault that comes
  once in several hundred times. The test stayed as it was; the next one that is lost would say more.
- **It came a second time, in the same test** (30 Dec 2026, #251, job 163162305919), and the kept logs say more. The 900 lines
  were written in 42 ms, and 18 ms after the last one adb's service wrote `connection terminated: write failed`. That service
  and Android's kernel had not restarted, and memory was not short. So the burst, which Gradle reads over adb as well, is the
  likely cause and not a proven one. The test now writes 50 lines at a time with 20 ms between them. What it checks is the same.

## Another split was worked out, and left

On 25 Dec 2026 the last 8 runs on main were worked out again with other splits, to shorten the slower shard. It would
have saved, in seconds (a minus is slower):

| Split | Median | Worst to best |
|---|---|---|
| The last shard's end work (the small module, the list of tests) moved to the first | 37 | -25 to 74 |
| Another hash of the name (crc32), and the same with the shards swapped | 53 and 18 | 2 to 101, and -2 to 70 |
| Whole classes by a hash (adler32) | 40 | -5 to 100 |
| By the times of the run before (7 runs) | 47 | -27 to 130 |
| A perfect split, which can only be known afterwards | 56 | 17 to 178 |

So the runner's own split stays. Even a perfect one saves less than a minute, and one slow machine costs more than that:
building and the gaps between modules took 83 to 338 s per shard. A better hash is luck that ends with the next new
tests, and any split of our own needs lists that the runner's does not. The end work may move when
`instrumented-shard.sh` is changed for another reason. The slowest tests mostly wait for the app's real limits, and
those stay as they ship.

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

Seen since:

- `exsurge.yml` with this check (run 51735197751 on main, 25 Dec 2026). Its emulator started with broken Wi-Fi, which was
  joined anew, and its 27 tests then passed.
- An emulator whose Wi-Fi broke by itself, cured by joining it anew (run 51705269750 on main, 25 Dec 2026). Its log has the
  same `Error adding route` line as #126's and the same mark on the network. Joining took 2.6 s, the internet was back
  4.2 s later, and all of the shard's 1069 tests then ran with no failure. If this repair is ever not enough, a new
  machine for a shard in which no test has started is the next thing to consider.
