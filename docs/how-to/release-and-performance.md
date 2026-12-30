---
title: Releases, tags, CI cancellation, signing keys and measured performance
kind: reference
updated: 2026-12-30
---

# Releases and performance

The rule itself is in `CLAUDE.md` (hard stop 3, the merge rule in Build & test, and Architecture), which every session loads and which wins if the two ever disagree; change the rule there and here in the same commit. This file is the full account: the procedure, the numbers and the incidents that earned it, moved from `CLAUDE.md` at commit `698933d9` on 2026-11-28.

## Remote, releases and signing

- Remote: `github.com/dewijones92/totum` (public; renamed from `dewiuniapp` on
  2026-07-25 — GitHub redirects the old URL, so stale clones keep working). Local
  clone is `~/code/totum`, and the Pi's is `~/code/totum`. The **signing**
  directories keep their old names on purpose (`~/code/dewiuniapp-signing`, the
  private `dewijones92/uniapp-signing-backup`): renaming anything holding release
  keys buys tidiness at the cost of risk. Default branch is
  `main`, and CI (GitHub Actions) must stay green.
- **Changes reach main only by pull request** ([ADR 248](../adr/0248-changes-reach-main-by-pull-request-with-required-checks-that-always-report-and-claude-merges-its-own-green-prs.md),
  2026-12-17; until 2026-12-17 pushing straight to main was fine). The ruleset is a file,
  `.github/rulesets/main.json`, applied and kept in step by `tools/ci/apply-ruleset.sh` (`--dry-run` shows the current
  state first): PRs with no approval needed, merge commit or squash, no force push, no deletion, no bypass (ruleset
  29841285). The four required checks are **`Quality gates + build`** (`ci.yml`), Aerarium's
  **`Gate (privacy, lint, types, unit, e2e)`** (`aerarium.yml`), and two that come from
  [the shared rules](https://github.com/dewijones92/semel-scriptum-ubique-valet) since 23 Dec 2026:
  **`pr-quality / pr-quality`** and **`AI review`**. Its README says what they check, how a finding is settled and how to
  make the gate look again. A file that is over 5 MB on purpose goes in `.github/pr-quality.json`.
  - **Escape hatch, Dewi's alone:** for an urgent revert, or when no review can be had, Dewi removes
    `AI review` from `.github/rulesets/main.json`, runs `tools/ci/apply-ruleset.sh`, merges, then puts it back and runs
    the script again. `bypass_actors` stays empty (ADR 248): a session never does this itself, it asks Dewi.

  The procedure:
  1. A branch for the related work, a commit for each step; preflight, detekt and the changed tests; push the branch.
  2. `gh pr create` with a Conventional Commit title (it becomes the merge commit's subject, so a line of the release
     notes) and the template filled in. Then `review-pr <n>`, and again after each push.
  3. `gh pr checks --watch` to the end. The emulator job runs on the PR in two shards (ADR 273) but is not required; a
     red one does not block the merge and still keeps main's build of it off Latest.
  4. `gh pr merge --merge --delete-branch` (default: keeps a builder's small commits for bisecting), or `--squash` when
     the commits are fix-ups of one change. No approval is needed.
  5. Watch main's run on the merge and its release, as below. **A merge is a push to main**: every rule below about
     pushes (waiting for the last run to end, cancellation, never re-running an old run) applies to merges.
  - **A required check must always report**, or a PR waits for it forever. `ci.yml` therefore has no path filter on
    pull requests: its `What changed (Totum)` job (`tools/ci/changed-areas.sh`) skips every job of an Aerarium-only PR,
    and a job skipped by `if:` counts as passing. `aerarium.yml` does the same the other way round in `What changed
    (Aerarium)`: a Totum-only PR gets the Aerarium gate as skipped. A renamed file counts under its old path too. It
    fails open (any doubt runs everything, a list whose lines name no file included). Preflight check 18 fails if a
    required check's job is renamed or its workflow gains a pull-request path filter, and if a job that calls a shared
    workflow gains an `if:` or no longer grants what `AI review` needs.
  - **Changing the required checks:** follow the order in ADR 248 ("Changing the ruleset"). A renamed check needs the
    new ruleset applied just before the PR that renames it merges, or that PR waits for the old name for ever.
  - Renovate merges its own PRs once every check is green (`platformAutomerge` stays off: GitHub's auto-merge would
    wait only for the required checks, not the emulator job).
- Every push to main publishes a signed APK to its **own** release, tagged
  `v0.1.<run number>` to match `versionName` (consumed by Dewi's Obtainium).
  This replaced a rolling `latest` tag on 2026-07-27: Obtainium's default
  version string for a GitHub source is the release *tag*, and a tag that
  never changes means an update is only ever detected via non-default
  settings. Now the tag, the release title and the installed app all agree.
- **Two channels** ([ADR 202](../adr/0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md),
  Dewi, 2026-11-28). The release is published as a **prerelease** (canary) by the `publish` job, about a minute after both the gate
  ("Quality gates + build") and the job that builds and signs it ("Signed release", beside the gate since 25 Dec 2026) are green
  (`gh release create --prerelease --latest=false`). The `promote` job in `ci.yml` makes it the repo's full, non-prerelease
  **"Latest release"** (stable) only when every job in that run has passed, both shards of the emulator job
  (`instrumented`) and the count of their tests (`instrumented-count`) included, and its number is higher than the current Latest's. Promotion PATCHes the existing release (`prerelease=false`,
  `make_latest=true`); nothing is rebuilt or re-signed. `/releases/latest/download/totum.apk` and `install.sh` are
  therefore the **stable** build. The decision is `tools/ci/promote-release.py` (tests: `promote_release_test.py`), and
  its reason is printed in the run log and job summary: `promoting v0.1.120 to Latest: ... newer stable is v0.1.118? no`
  or `not promoting v0.1.120: instrumented=failure; stays a prerelease`.
  - **Obtainium, set by Dewi (the repo cannot): Pixel 4a "Include prereleases" ON (gets every build); Pixel 7
    "Include prereleases" OFF (only builds that passed the emulator tests).**
  - **Instrumented red or cancelled:** that release stays a prerelease for good and blocks nothing: the next green run
    promotes itself. **Out of order:** a run whose number is lower than the current Latest's is never promoted, so
    Latest never moves backwards. **Nightly and manual runs** publish and promote nothing (the release steps and
    `promote` are push-to-main only); they only run the live phase. A re-run of just the failed jobs re-decides
    promotion.
  - **Stable moves only when a commit survives its run.** `cancel-in-progress` still cancels the older run when a newer
    push arrives, so a run is promoted only if no push lands before its emulator job ends; frequent pushes keep the
    Pixel 7 on the last stable build. Check which channel a build is on with
    `gh release list --limit 5 --json tagName,isPrerelease,isLatest`.
  - **"Signed release" red:** nothing is published and Latest stays. If it says the APK "must not be published", it was signed
    with another key than every release so far, and no phone could install it as an update: find out which key the secrets
    hold, and never change the fingerprint in `tools/ci/release-signature.py` to get past it.
  - **What is new in plain words** ([ADR 356](../adr/0356-what-is-new-is-told-in-plain-words-from-the-pull-requests.md)): the job `whats-new` makes `whats-new.json` and the text of the
    release from the comments of the merged pull requests (`tools/ci/whats-new.py`). It is green also when it made nothing: look for its warning on
    the run. A wrong text is written again with `review-pr <number> --explain`. A list keeps what it has, so releases that are out, and the lists after
    them, keep the old words.
  - A new CI job must be added to `promote`'s `needs` (preflight check 11 fails otherwise), or it would not gate stable.
  - The in-app out-of-date banner reads Latest (stable): it warns the Pixel 7 about a newer stable build and never warns
    the Pixel 4a about a newer canary.
- **Never re-run an older `main` CI run while one is in flight.** `ci.yml` sets
  `concurrency: cancel-in-progress` on `${{ github.ref }}`, so re-running an old
  run *cancels the current one* — and since the tip run is what publishes the
  rolling APK, that silently leaves Obtainium without a build. If an old run
  failed spuriously (it happens — a run can complete with zero jobs, which is a
  GitHub scheduling fault, not a test failure), just let the newer commit prove
  it: the tip is a superset. Learned 2026-07-25, at the cost of the Totum APK. A newer push cancels the older
  run too, but the release is published a minute after the gate and "Signed release" are done, so what gets cancelled is the later
  instrumented tests and the promotion, not the APK (2026-10-15: two "cancelled" runs had both released; since ADR 202
  such a release stays a prerelease). Check
  `gh release view <tag> --json targetCommitish` before concluding a fix did not ship. **But the build job
  ("Quality gates + build") takes about 15 to 30 min (24 and 25 Dec 2026) and the `publish` job after it needs a minute more, so pushes closer together than that
  release nothing** (2026-10-23: four pushes ~15 min apart, three cancelled builds, no release for an hour while a
  crash fix waited). So do not merge to main again before the last merge's release is Latest (about 20 to 30 min) or its run has ended red, or put several commits in one PR. After a red run the merge that repairs it need not wait, and a merge of only Aerarium or only the crash sink (`tools/crashlog-server/`, since 26 Dec 2026) starts no Totum run. After such a merge the commit of Latest is older than the tip of main, and that is right: nothing in the app or the CLI changed. Release signing key lives in
  three places, never this repo: locally at `/home/dewi/code/dewiuniapp-signing/`,
  in this repo's Actions secrets (CI signing; write-only), and backed up in
  the PRIVATE repo `dewijones92/uniapp-signing-backup` (survives laptop
  loss). versionCode is `100 + run number`, so it only ever increases.

## Performance (measured 2026-07-12, API-35 emulator)

- **Cold start** ~1.5s warm / ~3.3s first-ever. The embedded Python engine is
  never started AT launch, so startup pays nothing for it — keep it that way. Since
  2026-10-06 (Dewi's choice, ADR 11) it is warmed 10 s AFTER launch in the background
  (`TotumApplication.warmTheEngineSoon`, ~1.5 s on the emulator), so a session's first
  video does not pay ~2.7 s for it; never under instrumentation (`TotumTestRunner`).
- **Memory**: ~115MB idle; ~196MB once the Python interpreter is resident.
  Reasonable for an embedded CPython; watch it if it climbs.
- **APK**: release is **arm64-v8a only + R8 (minify + resource shrink)** →
  **~33MB**, down from 94MB. Debug stays multi-ABL/unminified for the emulator.
  Build a release for the emulator with `-PemulatorAbis` (adds x86_64).
  The release for phones is built with `-PphoneOnly` (no Python for x86_64, ADR 348). The two pull in opposite directions: together they give an
  app for the emulator without its Python, so never use both.
- R8 verified end-to-end on-device (podcasts, Room, Media3, Chaquopy/Python
  search all survive minification). App keep-rules: `app/proguard-rules.pro`
  (kept minimal — library consumer rules handle Room/Media3/Chaquopy/Compose).
