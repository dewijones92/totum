---
title: Releases, tags, CI cancellation, signing keys and measured performance
kind: reference
updated: 2026-12-18
---

# Releases and performance

The rule itself is in `CLAUDE.md` (hard stop 3, "Repo, signing, releases" and the Performance bullet of Build & test), which every session loads and which wins if the two ever disagree; change the rule there and here in the same commit. This file is the full account: the procedure, the numbers and the incidents that earned it, moved from `CLAUDE.md` at commit `698933d9` on 2026-11-28.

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
  state first): PRs with no approval needed, every review thread resolved, merge commit or squash, no force push, no
  deletion, no bypass (ruleset 29841285, active since 17 Dec 2026 19:17). The four required checks are
  **`Quality gates + build`** (`ci.yml`), **`pr-quality`**
  (`pr-quality.yml`: a Conventional Commit title, a description beyond the template, no file over 5 MB but the bundled
  ffmpeg/ffprobe, no secret names, valid YAML, relative links resolve; `python3 tools/ci/pr_quality.py files` runs the
  file half locally, and preflight runs it too) and Aerarium's **`Gate (privacy, lint, types, unit, e2e)`**
  (`aerarium.yml`), and since 18 Dec 2026 **`AI review`**, a commit status that `ai-review.yml` sets: green once
  CodeRabbit's check on the PR's current head concluded success with "Review completed", or a full CodeRabbit review
  (not a chat reply) is on the head (Renovate's PRs pass when Renovate wrote every commit, and a PR whose every file
  is path-filtered passes, but neither exemption while another open PR shares the head commit). Each gate run first
  posts pending ("Judging whether CodeRabbit has reviewed <sha>"), so a run that fails part-way leaves pending, never
  an earlier success; the one exception, a failure after an exemption's success is posted, fails the job with an
  `::error::` saying the success is still up. Under 10 stars CodeRabbit
  reviews only when asked, so **comment `@coderabbitai review` on the PR after opening it and after every push** (or
  tick "Trigger review" in its comment); the status turns green on its own when CodeRabbit's check finishes, and its
  threads must be resolved like anyone's.
  - **Pace: about one CodeRabbit review an hour** on the free tier under 10 stars, so a finding, its fix and the
    re-review take two hours or more. Batch fixes into one push before asking again. This, not the ~20 minutes of hard
    stop 3, is now what limits how fast changes land.
  - **Escape hatch, Dewi's alone:** for an urgent revert, or when CodeRabbit is down or out of quota, Dewi removes
    `AI review` from `.github/rulesets/main.json`, runs `tools/ci/apply-ruleset.sh`, merges, then puts it back and runs
    the script again. `bypass_actors` stays empty (ADR 248): a session never does this itself, it asks Dewi. A fork PR
    gets no status and cannot pass until Dewi relaxes the ruleset this way.
  - **Recovery:** if `AI review` is stuck at pending, judge the PR again with `gh workflow run ai-review.yml -f pr=<n>`
    (nothing re-runs the gate on its own when a CodeRabbit run is abandoned, and the run that posted pending did not
    fail, so `--failed` finds nothing to re-run); once it runs, a CodeRabbit run left unfinished for over 30 minutes no
    longer counts. The same dispatch settles a PR left at "Judging whether CodeRabbit has reviewed" because its head or base kept moving for three
    attempts (the log says so). If a gate run failed on an API error, `gh run rerun <id> --failed`. Or comment
    `@coderabbitai review` on the PR again.

  The procedure:
  1. A branch per feature; commit; preflight, detekt and the changed tests as before; push the branch.
  2. `gh pr create` with a Conventional Commit title (it becomes the merge commit's subject, so a line of the release
     notes) and the template filled in. `pr-quality` re-runs when the title or description is edited. Then
     `gh pr comment <n> --body "@coderabbitai review"`, and again after each push.
  3. `gh pr checks --watch` to the end. The emulator job runs on the PR but is not required; a red one does not block
     the merge and still keeps main's build of it off Latest.
  4. `gh pr merge --merge --delete-branch` (default: keeps a builder's small commits for bisecting), or `--squash` when
     the commits are fix-ups of one change. No approval is needed.
  5. Watch main's run on the merge and its release, as below. **A merge is a push to main**: every rule below about
     pushes (the ~20-minute spacing, cancellation, never re-running an old run) applies to merges, though the hourly
     CodeRabbit review above now spaces merges far more than that.
  - **A required check must always report**, or a PR waits for it forever. `ci.yml` therefore has no path filter on
    pull requests: its `What changed (Totum)` job (`tools/ci/changed-areas.sh`) skips every job of an Aerarium-only PR,
    and a job skipped by `if:` counts as passing. `aerarium.yml` does the same the other way round in `What changed
    (Aerarium)`: a Totum-only PR gets the Aerarium gate as skipped. A renamed file counts under its old path too. It
    fails open (any doubt runs everything, a list whose lines name no file included). Preflight check 18 fails if a
    required check's job is renamed or its workflow gains a pull-request path filter, and if the workflow posting
    `AI review` loses `statuses: write` or gains an `if:` that could skip a pull request.
  - **Switching the ruleset on, or changing its required checks:** only once the workflows that make every required
    check report are on main (before ADR 248's change merged, `aerarium.yml` filtered pull requests by path, so a
    Totum-only PR would wait for ever for the Aerarium gate). Run `tools/ci/apply-ruleset.sh --dry-run`, then
    `tools/ci/apply-ruleset.sh`. Both end by listing the open PRs and warning about any whose head commit has no
    check run or commit status for a required check (read-only `gh` calls). Push to each one it warns about, or close and reopen it, so
    its workflows run under the new triggers, and rerun the dry run until it warns about none.
  - Renovate merges its own PRs once every check is green (`platformAutomerge` stays off: GitHub's auto-merge would
    wait only for the required checks, not the emulator job).
- Every push to main publishes a signed APK to its **own** release, tagged
  `v0.1.<run number>` to match `versionName` (consumed by Dewi's Obtainium).
  This replaced a rolling `latest` tag on 2026-07-27: Obtainium's default
  version string for a GitHub source is the release *tag*, and a tag that
  never changes means an update is only ever detected via non-default
  settings. Now the tag, the release title and the installed app all agree.
- **Two channels** ([ADR 202](../adr/0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md),
  Dewi, 2026-11-28). The release is published as a **prerelease** (canary) the moment the build job ends
  (`gh release create --prerelease --latest=false`). The `promote` job in `ci.yml` makes it the repo's full, non-prerelease
  **"Latest release"** (stable) only when every job in that run has passed, the emulator job (`instrumented`) included,
  and its number is higher than the current Latest's. Promotion PATCHes the existing release (`prerelease=false`,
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
  run too, but the release is published as soon as the build job is done, so what gets cancelled is the later
  instrumented tests and the promotion, not the APK (2026-10-15: two "cancelled" runs had both released; since ADR 202
  such a release stays a prerelease). Check
  `gh release view <tag> --json targetCommitish` before concluding a fix did not ship. **But the build job
  ("Quality gates + build") takes ~17-19 min and publishes only at its end, so pushes closer together than that
  release nothing** (2026-10-23: four pushes ~15 min apart, three cancelled builds, no release for an hour while a
  crash fix waited). Leave ~20 min between pushes to main, which since ADR 248 means between merges, or put several commits in one PR. Since `AI review` (ADR 248's amendment) a PR waits about an hour for each CodeRabbit review, so that, not this spacing, is usually the pace limit. Release signing key lives in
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
- R8 verified end-to-end on-device (podcasts, Room, Media3, Chaquopy/Python
  search all survive minification). App keep-rules: `app/proguard-rules.pro`
  (kept minimal — library consumer rules handle Room/Media3/Chaquopy/Compose).
