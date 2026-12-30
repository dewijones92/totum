---
title: Two release channels, canary prereleases and a stable Latest promoted by the emulator tests
kind: adr
status: accepted
updated: 2026-12-30
---

# 202. Two release channels: canary prereleases and a stable Latest promoted by the emulator tests

- Status: Accepted
- Date: 2026-12-02
- Amends: [ADR 29](0029-an-out-of-date-build-says-so-on-every-tab.md) (what "Latest release" means)
- Amended by: [ADR 273](0273-the-emulator-tests-run-in-two-shards-and-a-count-proves-none-dropped-out.md) (24 Dec 2026): `instrumented` is two shards, and a promotion needs both and the job that
  counts their tests
- The two channels are Dewi's decision of 2026-11-28, from Fable's coaching plan. The promotion rule's details (what
  counts as a pass, the no-backwards guard, the read-back) were chosen by the builder and have not run on GitHub yet.

## Context

Until now every push to `main` published its signed APK as a full release, so it became "Latest" the moment the build
job ended (~17-19 min), before the emulator job (`instrumented`) had finished. `instrumented` was deliberately not a
dependency of the release, because a flaky emulator must not block the APK Dewi installs. The cost: a build that fails
the instrumented tests is still Latest and still what Obtainium installs. Run 602 published its APK with three red
device cases, and the release had to be marked prerelease by hand and v0.1.601 restored as Latest
(`docs/todos/playback-defects-0.1.601.md`).

Dewi has two phones. The Pixel 4a should get every build as soon as it exists; the Pixel 7 should only get builds whose
device tests passed.

## Decision

- **Canary.** Every push to `main` still publishes `v0.1.<run number>` as soon as the build job ends, but as a
  **prerelease** (`gh release create --prerelease --latest=false`). Tag, title, versionName, versionCode and assets are
  unchanged. Release notes compare against the previous release of any kind (the newest by `gh release list`), not
  against Latest, so each build's `## What's new` is still that build's own changes (ADR 130).
  *(Amended 2026-12-24: the build job builds, signs and gathers the files, and a job of its own, `publish`, creates the release
  from them about a minute later. It and `promote` are the only jobs whose token may write to the repo, both on a push to main
  only (preflight check 19). The signing key stays in the build job, in steps that run on a push to main only.)*
  *(Amended 2026-12-25: the signed build has a job of its own, see "The signed release beside the gate" below.)*
- **Stable.** A new job, `promote` ("Promote to Latest (stable channel)"), `needs` every other job in `ci.yml`
  (`verify-sponsorblock`, `verify-mock-youtube`, `instrumented`, `build`). It runs only on a push to `main`, with
  `!cancelled()` (never `always()`, which also runs a cancelled workflow's jobs). `tools/ci/promote-release.py` decides
  from the jobs' conclusions, this release's number and the current Latest's number; if it says promote, the job PATCHes
  the existing release with `prerelease=false` and `make_latest=true` and reads Latest back. **Nothing is rebuilt or
  re-signed: one APK per run, signed once.**
- **Promote only if** every job the run depends on is `success` (a `failure`, `cancelled` or `skipped` is not a pass, and
  a missing `build` or `instrumented` result is not either) **and** this release's number is higher than the current
  Latest's. An older run finishing after a newer one is therefore never promoted: **Latest never moves backwards.**
  `make_latest` is always set explicitly, never left to GitHub's date-based default.
- Every decision is written to the run log and job summary, e.g. `promoting v0.1.120 to Latest: build=success,
  instrumented=success, ... newer stable is v0.1.118? no`, or `not promoting v0.1.120: instrumented=failure; stays a
  prerelease`.
- `tools/ci/preflight.py` check 11 fails the build if a `gh release create` lacks `--prerelease --latest=false`, if
  anything that changes Latest does not set prerelease and make_latest or is not guarded by the promote decision, or if
  `promote` stops needing every other job, uses `always()`, or is not limited to a push to `main`.
- **Obtainium, set by Dewi:** Pixel 4a (canary): "Include prereleases" **ON**. Pixel 7 (stable): "Include prereleases"
  **OFF**. Nothing in the repo can set this.

## The signed release beside the gate (25 Dec 2026)

In main's last 16 green runs (24 and 25 December) it took 30 minutes in the middle case, and 23 to 39 in all, from the push
to Latest. The emulator shards ended after 20 to 27 minutes, but in 14 of the 16 the gate ended later, because it built the
signed APK last, for 5 to 8 minutes, and nothing else in the gate needs that APK.

- **A job of its own, `signed` ("Signed release")**, on a push to main only, builds and signs the APK, builds the command-line
  tool and gathers the files, beside `build` ("Quality gates + build"). It has the same Gradle call and the same files as
  before. The gate keeps its name and every check it had.
- **`publish` needs both, and says that each must have succeeded.** `!cancelled()` alone would also run it after a job that
  failed. `promote` needs `signed` like every other job, and a result that is missing, skipped, cancelled or red is a no.
- **The signing key moved with it** (agreed by the coordinating session, 25 Dec 2026). `signed` is the only job that is given
  it, installs nothing extra and runs no tests, where the gate runs every test and installs Python packages. The unpacked
  file is removed right after the build, also when the build failed.
- **Only our own key is published.** Android refuses an update signed with another key, so a release signed with the debug
  key could not be installed over the app on Dewi's phones. A secret that is missing stops the job before the build. Then
  `tools/ci/release-signature.py` asks `apksigner` who signed the finished APK, and any other certificate than
  `0be4124f…1ca6` stops it before the files are handed on. That is the certificate of nine published releases from
  v0.1.152, the oldest there is, to v0.1.1620. Nothing checked this before.
- **It reads Gradle's cache and writes none**, because the repository's caches are already over the 10 GB that GitHub keeps.
- `tools/ci/preflight.py` check 21 fails the build if `SIGNING_*` is mentioned in a second job, in any workflow, or in one
  that is not limited to a push to main, if the key file is not removed or the signature not checked, or if a job that
  creates a release does not wait for both.
- **Since 29 Dec 2026 `browser.yml` has a `signed` job too**, for Totum Browser
  ([ADR 334](0334-totum-browser-is-an-app-of-its-own-with-ublock-origin-in-it.md)). The check names both jobs, allows no third one, and holds
  each to every rule above. Replacing the files of a release counts as publishing, like creating one.

What it costs: one more runner on main, for about 7 to 11 minutes, also when the gate then turns red. Expected from those 16
runs: 24 to 25 minutes in the middle case. After that the emulator tests are what the release waits for.

Tried once on GitHub before it was merged (run 51758540448, 25 Dec 2026), this job alone, without any secret and publishing
nothing: it took 8.4 minutes; without the secrets the unpacking stopped; the APK, signed with the debug key instead, was
refused by name; and the published v0.1.1620 was accepted. The job with the real key, and the publishing that waits for it,
run for the first time on main.

**To go back**, revert the merge of the pull request that brought it: everything belongs together, the key in one job and the
checks that say so.

## What happens in each case

`build` in this table is the gate; since 25 Dec 2026 "publishes" also needs `signed` to have succeeded, and with `signed` red
nothing is published at all.

| Case | `build` | `instrumented` | Release | Latest |
|---|---|---|---|---|
| Normal | success, publishes a prerelease | success | promoted by `promote` | moves to this release |
| Instrumented red | success, publishes a prerelease | failure | stays a prerelease | unchanged |
| Cancelled (a newer push) | published if the build job had ended, else none | cancelled | stays a prerelease (the `promote` job is skipped: `!cancelled()`) | unchanged; the newer run can still promote |
| Older run finishing after a newer one was promoted | success | success | stays a prerelease | unchanged (the number is lower) |
| Nightly or manual run | no release steps (push-only) | runs, including the live phase | none created, none touched | unchanged (`promote` is skipped) |

A re-run of only the failed jobs re-evaluates `promote`: if the emulator job now passes, the prerelease is promoted, as
long as no newer release is Latest.

## Consequences

- **Stable moves less often.** A run is promoted only if it reaches the end of the emulator job without a newer push
  cancelling it (`cancel-in-progress` stays). Pushes made closer together than the emulator job takes keep the Pixel 7
  on the last stable build while the Pixel 4a follows every build that finished.
  *(Amended 2026-12-26: a push to main that touches only the crash sink, `tools/crashlog-server/`, starts no run of
  `ci.yml`, as one that touches only Aerarium does not. Renovate had merged a library of the sink (#179) and so cancelled
  a run whose release was already a canary. The sink has a workflow of its own, and its pull requests still run every
  check. After such a merge the commit of Latest is older than the tip of main.)*
- **"Latest" now means stable.** What reads it, and what that means for each:
  - The in-app out-of-date banner (`GitHubLatestRelease`, `releases/latest`, ADR 29) compares the installed version with
    the stable one. The Pixel 7 is warned about a newer stable build. The Pixel 4a is **never** warned about a newer
    canary, because a canary is ahead of Latest; Obtainium carries that channel.
  - What's new reads the installed build's own release by tag (`releases/tags/v<installed>`), which GitHub serves for
    a prerelease too, so it still works on a canary.
  - `install.sh` and the release notes' CLI one-liner use `releases/latest/download/`: the CLI installs from stable.
  - The Pi images (`server/*/Dockerfile`) download the release named by `TOTUM_VERSION` explicitly, so they can run a
    canary or a stable build as chosen.
  - `gh release view` with no tag, `releases/latest` and `/releases/latest/download/totum.apk` all mean the stable one.
- A canary that is never promoted (red or cancelled emulator job) stays a prerelease for good; nothing prunes releases.
- The emulator job on a push skips the live YouTube phase (it runs nightly and by hand), so "instrumented passed" means
  the non-live instrumented suite passed.

## Not verified

The workflow cannot run until it is pushed. Verified locally: the decision script's tests, the preflight checks, the
promote job's shell against a stub `gh` (promote, red, cancelled, older, no Latest, API error), and that
`gh release list --json` and `releases/latest` answer as the workflow expects. Not verified until the first runs: that
`gh release create --prerelease --latest=false` and the PATCH behave as documented on GitHub's side, and that the
`promote` job is skipped, not run, when a push cancels its run.

## Amendment, 30 Dec 2026: one more job before the release

`whats-new` makes the list of what is new ([ADR 356](0356-what-is-new-is-told-in-plain-words-from-the-pull-requests.md)). `publish` and `promote` wait for it, and it cannot be
red: each of its steps may fail. `promote-release.py` is as it was.
