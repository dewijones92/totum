---
title: The Exsurge emulator job does not name a lost emulator
kind: todo
status: open
updated: 2026-12-25
---

# The Exsurge emulator job does not name a lost emulator

When adb loses the emulator during the tests, `ci.yml`'s shards say so and keep what can explain it
(`tools/ci/emulator-lost.py`, ADR 273). The emulator job of `.github/workflows/exsurge.yml` runs Gradle itself and does not
call that script, so there it would still end in "Test failed with status -1" with nothing kept.

To do: `emulator-lost.py before` just before its Gradle line and `after` when Gradle has failed, both under `timeout` and
with Gradle's exit code kept, as in `tools/ci/instrumented-shard.sh`. The job already uploads `build/ci-logs/`.
