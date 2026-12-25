---
title: The gate, the opt-in suites and suppressing a warning
kind: reference
updated: 2026-12-25
---

# Build and test

The rule itself is in `CLAUDE.md` ("Build & test"), which every session loads and which wins if the two ever disagree. This file is the detail, moved from `CLAUDE.md` on 2026-12-22.

```bash
./gradlew assembleDebug          # build debug APK
./gradlew detekt cpdCheck :cli:installDist lint testDebugUnitTest test koverVerify assembleDebugAndroidTest   # the full gate
./gradlew connectedDebugAndroidTest  # instrumented tests (device/emulator needed): NEVER on the signed-in emulator, hard stop 1
./gradlew :core:sound:test -Ptotum.audioQualityTests   # skip-silence + boost on real speech (needs ffmpeg)
```

- A builder brief names that full gate, not an `:app`-only shortcut: unprefixed tasks run in every module, as CI does. CI's "Quality gates + build" runs the same checks, but builds `:cli:installDist` only on main, so a broken CLI build shows up before a merge only if you run it.
- **A changed screen is looked at in CI.** `TestShots.take("lock-badge")` in an instrumented test keeps a screenshot, and the claim `- lock-badge (screenshot): …` under "📸 Evidence" in the pull request has the reviewer look at it. While the page is still one colour the picture waits, up to 5 seconds, because the first ones of a run came out black (24 Dec 2026, #128). A `(test "…")` claim is looked up in the results of every module. [How that works](https://github.com/dewijones92/semel-scriptum-ubique-valet#readme). To see the shots of a local run, add `-e shots 1` to the `am instrument` command in [emulator.md](emulator.md), then `adb pull /sdcard/Android/data/com.dewijones92.totum/files/shots`. In CI, Gradle copies them back itself. The evidence step holds 50 files for each of the two emulator jobs; past that, `tools/ci/pick-evidence.py` leaves out pictures the description does not name anywhere, and the log says which, and which claimed pictures were kept or were not in that job.
- **CI runs the instrumented tests in two shards** ([ADR 273](../adr/0273-the-emulator-tests-run-in-two-shards-and-a-count-proves-none-dropped-out.md)), so a test's reports are in `instrumented-reports-1-attempt-1` or `instrumented-reports-2-attempt-1` (a shard that is run again adds an `attempt-2`), and "Every instrumented test ran once" fails if one ran in neither or in both. To see which shard has a test, look for it in the `ran-tests.txt` of each.
- **"The emulator is at fault, not this change"** on an emulator job means `tools/ci/emulator-ready.py` found it without internet over Wi-Fi, without mobile data behind it, or with a window in front of the home screen, and one repair did not help. No test has run: run that job again, and look for no bug. A warning "Emulator repaired" means the repair worked. The line "ready after" says how long each part took. The start's own log is `build/ci-logs/logcat-start.txt` in the reports, and after a repair or a stop `dumpsys-*.txt`, `ip-*.txt` and `radio-log.txt` beside it say how Android's networks, Wi-Fi, SIM and windows were.
- **"adb lost the emulator"** on an emulator job means the emulator went away while the tests ran, and the message names the test that was running. That test is not proven guilty, and nor is the machine: read `build/ci-logs/emulator-lost/` in the reports first (`logcat.txt`, `kernel.txt`, `adb-server.txt`, `host.txt`). The "Test failed with status -1" beside it is only how Gradle writes a test it never heard the end of.
- **A CI job installs Ubuntu packages with `tools/ci/apt-install.sh`, and Playwright's Chromium with `tools/ci/install-chromium.sh`**, never with `apt-get` or `--with-deps` itself (a test refuses it). Only the download is limited, to 120 s, and only the download is tried once more, from the next mirror in the runner's list. "apt could not download … in two attempts" means two mirrors were slow or away: the lines above it say which file each one was at. "Downloaded … but could not install it" is not the network's, so look for the real fault.
- **Kept local because CI cannot do it:** the soak (real YouTube, signed in, home network).
- **`preflight.py` is part of the gate, not an extra** (Dewi, 2026-08-18: *"shift left to catch stuff faster"*): it catches what `detekt lint test koverVerify` cannot (a live test missing from the CI exclusion list; a shell variable that does not survive `android-emulator-runner`, which runs **each line** of `script:` in its own shell). Run `tools/ci/install-hooks.sh` once per clone (`core.hooksPath -> .githooks`) so it runs on every `git push`; the hook is deliberately **only** the sub-second checks (`--no-verify` bypasses it). It runs the Python suites up to four at a time; a new one that measures real time or reuses a port it looked up goes in `TIMED_PYTHON_TESTS`, whose suites never run beside each other.
- **detekt's limits, to know before you push.** A detekt red costs a pull request a new round, and of 42 of them (22 to 25 Dec 2026) 25 were only about size, naming or line length. The numbers live in [`config/detekt/detekt.yml`](../../config/detekt/detekt.yml), and where it says nothing in detekt's own defaults (`default-detekt-config.yml` of the version in `gradle/libs.versions.toml`); this list copies them, as of 1.23.8, so if they differ those are right. Almost every threshold is itself already too many:
  - `CyclomaticComplexMethod`, threshold 15 (default): 14 at most in a function.
  - `LongMethod`, threshold 80: 79 lines of code at most in a function.
  - `TooManyFunctions`, `thresholdInFiles` 15 and `thresholdInClasses` 15: 14 at most at the top of a file, and in a class. In an interface, an object or an enum the threshold is 11 (default). Tests are left out.
  - `LargeClass`, threshold 600 (default): 599 lines of code at most in a class.
  - `LongParameterList`, `functionThreshold` 6 and `constructorThreshold` 7 (default): 5 at most for a function and 6 for a constructor. Parameters with a default value do not count, and composables and data classes are left out.
  - `NestedBlockDepth`, threshold 4, and `ComplexCondition`, threshold 4 (default): 3 at most.
  - `ThrowsCount`, max 2 (default), and `ReturnCount`, max 6 without guard clauses: here the number itself is still allowed.
  - `MaxLineLength`, 120 (default, and `.editorconfig`), comments and tests too: 120 is still allowed.
  - `MatchingDeclarationName`: a file whose only class or object that is not private comes first is named after it.
- The live YouTube instrumented phase runs **nightly and by hand** (`gh workflow run ci.yml --ref main`), not on push. A live e2e goes behind `tools/ci/live-test-via-home.sh`, which is allowed to skip.
- `-Ptotum.exsurgeTests` does not ADD Exsurge's tests, it RESTRICTS every module's test task to them: run it as its own command (with another module's `test` it reports "0 tests", which reads as a pass; `--tests '*ExsurgeControllerTest'` without the flag runs none and still succeeds).
- The audio-quality suite is excluded from `test` and runs in CI only when a push touches the silence/boost code (`.github/workflows/audio-quality.yml`): run it yourself when you change that code, and name any new source file there so the workflow's `paths:` match (preflight fails otherwise).
- **Suppressing a warning is Claude's call, case by case** (Dewi, 2026-10-21), for detekt, lint, the compiler or any other: when a rule fights the code's shape (a binary-format parser full of offsets, an adapter whose size is its interface, a `Player` wrapper that is all overrides, a wake lock held across calls by design), suppress it on that declaration and say why in the commit message; when it points at a real smell (a long method doing several things, a tangled condition), fix the code.
- detekt autocorrects and still fails the run that found the issue, per module and fail-fast: rerun before editing (a build that touched N modules can need N reruns); only a rule it cannot autocorrect (`LongMethod`, `TooManyFunctions`, `MaxLineLength`) needs a hand.
- Quick loops: `DEBUG_CAST` and `DEBUG_QUEUE_PLAY_ALL` broadcasts instead of screen taps; `tools/cast-bench/bench.sh`.
