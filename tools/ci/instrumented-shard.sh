#!/bin/sh
# Runs one shard of the instrumented tests on CI's emulator, and writes down what ran.
# Usage: instrumented-shard.sh <index from 0> <number of shards>
#
# The test runner puts each test in one shard by a hash of its name, so every shard runs part of every module.
# A module of three tests can leave a shard with none, which Gradle may call a failure, so that one runs whole, in the
# last shard. The last shard also asks the runner for every test there is; the job after the shards compares that list
# with what they ran (tools/ci/instrumented-tests.py).
#
# CI only: Gradle uninstalls the app when it finishes, which on the signed-in emulator destroys the YouTube sign-in
# (hard stop 1 in CLAUDE.md).
set -u

if [ "$#" -ne 2 ]; then
    echo "usage: instrumented-shard.sh <index from 0> <number of shards>" >&2
    exit 2
fi
if [ "${GITHUB_ACTIONS:-}" != true ]; then
    echo "instrumented-shard.sh runs on GitHub Actions only: it would uninstall the app from this device" >&2
    exit 2
fi
index=$1
count=$2
WHOLE=:lib:ytdlp-chaquopy:connectedDebugAndroidTest
# Run on a TV by tv.yml, so that the TV app can never hold up a release of the phone app (ADR 297).
ON_A_TV=:tv:connectedDebugAndroidTest

# The live tests are left out: YouTube refuses CI's address. The list is the one live-test-via-home.sh runs.
# `[[:space:]]` rather than `\s`, which is a GNU extension and not POSIX ERE.
L=$(grep -vE '^[[:space:]]*(#|$)' tools/ci/live-instrumented-tests.txt | sed 's/^manual://' | paste -sd,)
if [ -z "$L" ]; then
    echo "live list parsed EMPTY - refusing to run with no exclusions"
    exit 1
fi
echo "excluding live tests: $L"

connected() {
    ./gradlew --no-daemon "$@" \
        -Pandroid.testInstrumentationRunnerArguments.notClass="$L" \
        -Pandroid.testInstrumentationRunnerArguments.shots=no-heads-ups
}

# After the first failure, and before anything else touches the emulator: was it still there? It keeps what it finds and
# names a lost one. It changes no result, and cannot hold the job up: it has a limit of its own and this one.
look() {
    timeout -k 5 70 python3 tools/ci/emulator-lost.py after || echo "dewidebug emulator-lost: stopped or could not run"
}

result=0
timeout -k 5 30 python3 tools/ci/emulator-lost.py before || echo "dewidebug emulator-lost: stopped or could not run"
connected connectedDebugAndroidTest -x "$WHOLE" -x "$ON_A_TV" \
    -Pandroid.testInstrumentationRunnerArguments.numShards="$count" \
    -Pandroid.testInstrumentationRunnerArguments.shardIndex="$index" || { result=$?; look; }
last=$((count - 1))
if [ "$index" -eq "$last" ]; then
    connected "$WHOLE" || { failed=$?; [ "$result" -ne 0 ] || look; result=$failed; }
fi
# After a failure there is nothing to count: the job is red already.
if [ "$result" -ne 0 ]; then
    exit "$result"
fi

# Now, because the live phase that may follow writes its own results over these.
python3 tools/ci/instrumented-tests.py ran || exit 1
if [ "$index" -eq "$last" ]; then
    # Gradle took the test apps off the device again when it finished.
    ./gradlew --no-daemon installDebug installDebugAndroidTest -x :tv:installDebug -x :tv:installDebugAndroidTest || exit 1
    python3 tools/ci/instrumented-tests.py list --not-class "$L" || exit 1
fi
