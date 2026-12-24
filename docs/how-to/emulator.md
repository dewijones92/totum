---
title: The emulator totum-api35 and its perishable YouTube sign-in
kind: reference
updated: 2026-12-24
---

# The emulator

The rule itself is in `CLAUDE.md` (hard stops 1 and 2), which every session loads and which wins if the two ever disagree; change the rule there and here in the same commit. This file is the full account: the procedure, the numbers and the incidents that earned it, moved from `CLAUDE.md` at commit `698933d9` on 2026-11-28.

### The emulator: `totum-api35`, and its YouTube sign-in is perishable

The project's emulator AVD is **`totum-api35`** (API 35, x86_64). Boot it with
`-gpu swiftshader_indirect` — the hardware GPU segfaults on sustained 4K/live decode and takes the whole
emulator down mid-test.

**One emulator, owned by the orchestrator** (2026-11-13: two builders each booted `totum-api35` at once, both
copies died, and RAM allows only one). The orchestrator boots it; a builder never does. A builder takes
`flock /tmp/totum-emulator.lock` for each short session and checks `adb -s emulator-5554 emu avd name` says
`totum-api35` (another session's SmartTube emulator has used 5554). Install the app and test APKs AND run the tests inside one lock hold: another
builder's install between them swaps the app under the test and fails it falsely (seen 2026-11-13). Boot with the isolated **36.6.11** binary,
because the SDK's 37.2 hangs and crashes on a cold start here: `systemd-run --user --scope
/home/dewi/claude-tasks/totum-playback-fixes-20261012/emulator-36/emulator/emulator -avd totum-api35 -no-window -gpu
swiftshader_indirect -no-boot-anim -no-audio -no-snapshot -cores 2 -memory 2048` (its own scope, so an OOM kill takes
the emulator, not the session).

To reproduce a report with the phone's own queue and settings, `tools/emulator/load-state.sh [dump]` loads the newest state dump from the Pi (read-only ssh) into `totum-api35` through the debug-only `StateDebugReceiver`, never touching the sign-in ([ADR 159](../adr/0159-a-crash-screen-and-a-state-dump-for-every-report.md)); it finds the AVD by name because the serial is not always 5554.

**It is signed IN as of 2026-08-20 17:26.** Do not trust that sentence — this section has been wrong in
both directions within a day, so **check** rather than read: a non-empty `youtube_account.xml` in
`run-as com.dewijones92.totum ls -l shared_prefs/` is the only answer that counts. It was signed out
twice in two days, each time by an unclean kill (WSL restarting) bringing the emulator back on an older
snapshot, once with the app not even installed. A sign-in survives an ordinary reboot only if the
emulator is shut down cleanly.

**But losing it is now cheap, and that is the point.** The token is backed up off-device at
`~/.credentials/totum-emulator/youtube_account.xml` (600, outside the repo — it is a real OAuth
credential), and `tools/emulator/restore-youtube-signin.sh` puts it back in about two seconds. The
**refresh token is long-lived**, so a restore works months later: the app exchanges it for a fresh
access token on the next call. Restore first; ask Dewi for a new code only if the restore fails.
Verified end to end on 2026-08-20 — restore, then `SignInOnThisDeviceTest` returns immediately with
`signin already signed in — nothing to do`, which is the cheapest signed-in check there is.

**A fresh sign-in is expensive, whoever holds it.** It needs a device code approved by hand at
google.com/device: the automation browser profile is signed out, so nobody but Dewi can do it, and a
code is single-use and short-lived. So treat the token as an asset:

- **`./gradlew connectedAndroidTest` UNINSTALLS the app when it finishes**, which destroys the sign-in.
  So does `pm clear` and any reinstall that wipes data. Check `run-as com.dewijones92.totum ls
  shared_prefs/` for a non-empty `youtube_account.xml` before and after anything drastic.
- **A test must never touch the real token store.** `SharedPrefsTokenStore` takes a `prefsName` for
  exactly that reason — `ASignInSurvivesTheProcessTest` clears its own file, and the version that used
  the default signed the device out (2026-08-19, throwing away an approval from minutes earlier).
- **Never run instrumented tests via `./gradlew` while signed in.** Use
  `adb shell am instrument -w -r -e class <FQN> com.dewijones92.totum.test/com.dewijones92.totum.TotumTestRunner`
  against an already-installed APK, and `adb install -r` (never `-t` fresh) when the APK must change.
- To sign in without the UI, run `SignInOnThisDeviceTest` and watch logcat for `dewidebug signin code`.
  It drives the real `YouTubeAccount.signIn()`, which persists the tokens itself — and it early-returns
  when already signed in, so it doubles as the signed-in assertion. Back the token up again afterwards.

**Run every new or changed instrumented UI test at 320x640 @ 160 dpi before pushing** (CI's emulator, the `android-emulator-runner` default), as well as at the emulator's own 1080x2400 @ 420: `tools/emulator/small-screen-itest.sh <test class FQN>...` does it (below). A control below the fold of a scrollable screen is clipped to `Rect(0,0,0,0)` there and `performClick` taps nothing, so the test needs `performScrollTo()` first (`TargetBarAcrossTabsTest`, red on CI run 48364867967, 2026-12-09). In a `LazyColumn` the node is not even composed below the fold, so scroll the list to it with `performScrollToNode`; the shared helper is `ComposeTestRule.scrollListTo(target, list)` / `scrollListToText(text, list)` in `app/src/androidTest/.../ui/ComposeScrolling.kt` (`PutInOrderTest` and `QueueGroupCollapseTest` each failed on CI, 2026-12-12, passing locally, until they scrolled). A list that scrolls itself when it opens (the queues jump to the playing row, ADR 243) needs the other direction: `ComposeTestRule.scrollListToTopUntil(shown, list)` scrolls to index 0 until the node at the top is composed (`TargetBarAcrossTabsTest`, red on PR #60's CI, 2026-12-17).

**`tools/emulator/small-screen-itest.sh`: when to use it.** Any change to a screen's height or to a list's rows (a taller row, a new header, banner or card above a list, a bigger sheet), and any new or changed instrumented test that asserts a node is displayed or taps it. It must run when a screen got taller or a list got longer, not only when a test changed: the test that fails is often a different one (wave E made queue rows taller and `QueueGroupCollapseTest` went red on CI).

- **Usage:** `tools/emulator/small-screen-itest.sh com.dewijones92.totum.ui.QueueGroupCollapseTest com.dewijones92.totum.ui.queue.PutInOrderTest`. Several classes go to one `am instrument -e class A,B` run. Optional environment: `ANDROID_SERIAL` (default `emulator-5554`), `TIMEOUT_S` (default 900), `TOTUM_EMULATOR_LOCK_HELD=1` when the caller already holds `/tmp/totum-emulator.lock` (otherwise the script waits up to 600 s for it and holds it for the whole run).
- **What it does:** checks `adb emu avd name` says `totum-api35`, checks the app and test packages are installed, prints `youtube_account.xml`'s size, each package's `lastUpdateTime` and the screen before, sets `wm size 320x640` and `wm density 160`, runs `am instrument -w -r -e class <classes> com.dewijones92.totum.test/com.dewijones92.totum.TotumTestRunner` with a 30 s heartbeat and a timeout, and prints a passed/failed count with each failed `Class#test` (the raw output is in the `/tmp/small-screen-itest.*.log` it names). An `EXIT`/`INT`/`TERM` trap ALWAYS runs `wm size reset` and `wm density reset`, then prints the screen and `youtube_account.xml` again; a changed sign-in size exits 3 and says to run `restore-youtube-signin.sh`.
- **What it never does** (hard stop 1): install, uninstall, `pm clear`, or run gradle. It tests the APKs that are on the device, so when the code under test changed the orchestrator builds both APKs and `adb install -r`s them first (never `-t` fresh), inside the same lock hold; the `lastUpdateTime` lines it prints say whether they are the current ones. `tools/ci/preflight.py` fails if the script ever gains one of those commands or loses its reset trap.
- **Exit codes:** 0 passed, 1 a test failed or the run did not finish, 2 a precondition failed (nothing was changed), 3 the sign-in file changed size.
- **Where 320x640 @ 160 comes from** (checked 2026-12-12 against the `instrumented-reports` artifact of CI run 48903354978): its per-test logcat has `densityDpi=160`, `ScreenWidthDp=320`, `smallestScreenWidthDp=320`, `h640dp` and `window=320x640dp`. `ci.yml` sets `api-level: 35`, `target: google_apis`, `arch: x86_64` and no `profile`, so the runner builds its default AVD. A height of 640 dp is 1080x1920 @ 480 or 320x640 @ 160; at 160 dpi a pixel is a dp, so `wm size 320x640` is the exact match.

**Instrumented tests leave the device's state as they found it** (2026-12-12: `DiagnosticsContentTest` enqueued a probe into the app's real queue and then called `clear()`, so every run emptied the queue of `totum-api35`, including a state loaded with `tools/emulator/load-state.sh` for an end-of-batch pass; the sweep that followed found 33 tests in `:app` doing some version of it: `queue.clear()` at both ends, `setPlaybackMode(AUTO)` where the old value was never read, `setSkipSilence(false)` over a saved choice).

- **The rule.** A `:app` instrumented test that reaches the real app (`TotumApplication.container`, `MainActivity`, a real store) declares `@get:Rule(order = LeavesTheAppAsItFound.OUTERMOST) val leavesTheAppAsItFound = LeavesTheAppAsItFound()` (`app/src/androidTest/.../support/`). `OUTERMOST` matters: the rule has to wrap `@Before`/`@After` and any `ActivityScenarioRule`, so it reads before they run and restores after they finish. The restore code is one place, `FoundAppState`; a test never writes its own.
- **What it reads before, and puts back after:** the queue (entries, groups, cursor, remembered place, play-next chain; waits for the saved queue to load first and for the restored one to be saved; if the queue changes again while it waits for the save, it puts it back again, up to its 10 s deadline, and logs `dewidebug the queue changed again after put-back #N`), every `AppPreferences` setting (only the ones that differ, through the app's own setters), the saved playback speed, skip-silence and volume boost, the play history (order, not timestamps), per-item progress, downloads (a download the test started is cancelled and deleted, its remembered cancel forgotten), the `filesDir/stats` event files (cut back to their earlier length) and the pending diagnostics reports (the ones the test wrote are deleted). It then compares: a test that passed fails with what could not be put back, and a test that failed keeps its own failure with the restore problem attached as suppressed. `LeavesTheAppAsItFoundTest` runs the rule around a statement that changes all of it.
- **What it does not cover, and why:** the YouTube token store (hard stop 1: never read or written by a test helper); Exsurge's memory, outcomes and laurels, and the daily-alarm store (the controllers cache them in memory with no reload, so the Exsurge tests restore the settings they change and nothing else; `load-state.sh` does not load either); the item the player was holding (`nowPlaying` is not restorable and the tests stop the player); a download that existed before the test and that the test deleted (the file is gone; the rule logs it); a stats event the recorder writes after the 1.5 s settle that precedes the restore; and queue work a test started that lands after the put-back has finished, or that has not landed when the rule first looks (it then sees the queue as found and does nothing). So a test that starts queue work it does not wait for in its body (a share's resolve, a `playNow` on an app scope) ends that work in `@After` and checks its own end line: `ReplayedShareIsIgnoredTest` waits up to 10 s for each share's `shared link done ->`, then cancels and joins the rest through `SharesInFlight`. Work that can ask YouTube needs one thing more, because a yt-dlp extraction cannot be interrupted and takes a minute or more when CI is refused: answer its links from the device with `support/LinksAnsweredHere`.
- **Preferred over the rule:** a test that does not need the real container should use `FakeAppContainer`. `DiagnosticsContentTest` cannot: the report is built by the real container from its real queue, downloads and settings, and that is what it asserts.
- **The guard.** `tools/ci/preflight.py` check 16 fails an `app/src/androidTest` file that has a `@Test`, names `TotumApplication` or `MainActivity` in code, and does not mention `LeavesTheAppAsItFound`, unless the file is in `REAL_APP_TEST_EXEMPT` with a reason (tests that only ask the real account for a token, draw a screen, or replace `MainActivity`'s content with a fake). False positives it accepts: a test that names `MainActivity` only to read its intent extras, and a test that names the rule only in a string. False negatives it accepts: a test that reaches a real store without those two names (`SharedPrefsAppPreferences(context)` on the default file, a `Room.databaseBuilder` with the real file name), and a test whose rule is declared but not outermost.

**A Compose change is not verified until the screen has been LOOKED AT.** 2026-09-07: eleven queue UI
tests were green while every queue row shipped solid red with its drag handle hidden (cbf9916). A test
asserts the state it was written to assert; a screenshot (`adb exec-out screencap -p`) catches what nobody
thought to assert. Screenshot the changed screen on the emulator before calling UI work done.

Signed-in state matters for more than convenience: the subs feed, history, comments and likes all need
it, and (since the TV `/player` works again, 2026-09-06) `docs/todos/youtube-requires-attestation.md` turns on whether a **signed-in TV SABR session** behaves
differently from an anonymous one — which cannot be tested on a signed-out device.

- JDK 21 lives at `/home/dewi/code/jdk/`; Android SDK at `/home/dewi/code/android-sdk`
  (see `local.properties`, not committed).
- The `android` CLI (`~/.local/bin/android`) is available for emulators, screenshots,
  layout inspection, and docs search.
