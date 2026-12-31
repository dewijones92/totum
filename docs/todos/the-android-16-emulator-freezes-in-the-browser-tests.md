---
title: The Android 16 emulator freezes now and then in the browser's tests
kind: todo
status: open 2026-12-29 (seen twice, in two tests; the cause is a guess)
updated: 2026-12-30
---

# The Android 16 emulator freezes now and then in the browser's tests

In the job "The browser on Android 16" the emulator stopped answering twice on 29 December 2026. No test was red. The test that
ran did not end, and Gradle was stopped at its limit, 25 minutes then (exit code 124), so the job has no test results, only the device's log.

| | First | Second |
|---|---|---|
| Run | [52559772128](https://github.com/dewijones92/totum/actions/runs/52559772128), first try | [52618022229](https://github.com/dewijones92/totum/actions/runs/52618022229) |
| Test | `WallsTest.aSiteThatThePersonTypedMaySendThemToAnotherSiteAndNotIntoTheHome`, with uBlock | `NewTabWallsTest.aNewWindowLeadsNobodyIntoTheHomeByAName`, with uBlock |
| It started | 16:27:33 | 21:56:23 |
| The graphics process was stopped | 16:27:53 | 21:57:07 |
| The log's last line | 16:29:01 | 22:00:01 |

Both logs say the same, in this order:

```
Gecko   : [GFX1-]: Killing GPU process due to IPC reply timeout
Gecko   : [GFX1-]: Failed to resume compositor from SyncResumeResizeCompositor
Choreographer: Skipped 604 frames!  The application may be doing too much work on its main thread.
Gecko   : [GFX1-]: CompositorBridgeChild receives IPC close with reason=AbnormalShutdown
ActivityManager: Process com.dewijones92.totum.browser:gpu_disable_art_image_ (pid …) has died: fg  BTOP
sched   : RT throttling activated
```

So the browser waited about 10 seconds (604 frames) for the engine's graphics process and then stopped it. Then the whole device went
quiet, not only the browser.

Six jobs of the same evening that ran to their end (two on Android 8, two on 14, two on 16) have neither the first line nor the last.

**A guess, not proven:** the emulator draws without a graphics chip (`-gpu swiftshader_indirect`), and that drawing gets stuck. Nothing
shows that a real tablet does this.

## When it happens again

- Look for "Killing GPU process" in `build/ci-logs/logcat.txt` of the job's reports, and add the run and the test to the table.
- Run that one job again. A longer time limit is no cure: a frozen emulator does not come back.
- The same test a third time would point at the test and not at the emulator: then look at what it does to the picture.

**Not a freeze, though it ends the same way:** in [run 52695850567](https://github.com/dewijones92/totum/actions/runs/52695850567) the tests
on Android 16 were alive to the last second. 67 of 71 had passed, none was red, and the 25 minutes were over. The limit was from the time of
51 tests, and the same 67 tests took Android 16 about half as long again as Android 14. The limit is 35 minutes since 30 December.
In that log "Killing GPU process" is not there, and tests end until the last minute.

If Android 16 comes within 5 minutes of that limit, split the suite in two, or move the tests that need no engine to the JVM. The limit is
not raised a third time.
