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
- **A promotion needs both shards and the count.** The job is still called `instrumented`, whose result is a success only
  when every shard's is, and `promote` needs `instrumented-count` too.
- **What there must be one of stays one.** The live YouTube phase (nightly and by hand) runs in the first shard only. Each
  shard uploads `instrumented-reports-<number>` and its own evidence, so the 50-picture limit holds for each, and a
  claimed picture may be in either.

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

Not seen yet:

- Re-running only a failed shard, where the count has to find the other shard's results from the attempt before.
- The emulator download trying again after a real corrupt download. Its script has tests against a stand-in.
