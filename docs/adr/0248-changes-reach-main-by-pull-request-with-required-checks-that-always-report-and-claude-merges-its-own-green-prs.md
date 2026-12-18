---
title: Changes reach main by pull request, with required checks that always report, and Claude merges its own green PRs
kind: adr
status: accepted
updated: 2026-12-18
---

# 248. Changes reach main by pull request, with required checks that always report, and Claude merges its own green PRs

- Status: Accepted. The files land first; the ruleset is switched on afterwards by the orchestrator with Dewi's go
  (`tools/ci/apply-ruleset.sh`), and whoever switches it on adds the date here. Until then this is the working rule,
  not yet an enforced one. **Switching it on, in this order:** (1) merge this change to main first: until it is there,
  `aerarium.yml` filters pull requests by path, so a Totum-only PR gets no `Gate (privacy, lint, types, unit, e2e)` run
  and, once that check is required, waits for it for ever; (2) `tools/ci/apply-ruleset.sh --dry-run`, then
  `tools/ci/apply-ruleset.sh`; (3) read its last lines: it lists every open PR (`gh api …/pulls?state=open`) and warns
  about any whose head commit has no check run for one of the three required checks (read-only calls); (4) push to each
  PR it warns about, or close and reopen it, so the PR's workflows run under the new triggers, and run the dry run again
  until it warns about none.
- Date: 2026-12-17
- Extends: [ADR 41](0041-renovate-runs-at-weekends-and-media3-waits-for-a-soak.md) (Renovate's automerge),
  [ADR 202](0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md) (the
  release channels, unchanged), [Aerarium ADR 0001](../../aerarium/docs/adr/0001-a-second-app-in-the-totum-repo.md)
  (CI split by path)
- Source: decided with Dewi on 2026-12-17 (relayed by the orchestrator): the copied checks and what is not copied, the
  required checks, a required check that always reports, Claude merging its own PRs with no approval, merge commits
  and squash both allowed, the ruleset kept as a file and applied later, and the rules below. Later the same day Dewi
  added Aerarium's gate as a third required check (the orchestrator's recommendation, after this ADR first listed it as
  a possible follow-up). The default merge method, keeping Renovate's own automerge, the fail-open `changes` job and the
  two preflight checks are Claude's call.

## Context

`main` had no protection. Every session pushed to it directly, and every push to main publishes a signed APK (ADR 202),
so a red build was found only after it had already become a release, and nothing stopped a session pushing over another
one's work. The PR-only gates of another of Dewi's repos (a Conventional Commit title, a real description, no file over
5 MB, no secrets, valid YAML, no broken relative link, required checks, no force push) had worked there.

Two traps came with copying them. `ci.yml` ignored `aerarium/**` on pull requests, and a workflow that a path filter
never starts reports nothing, so a required check from it would leave an Aerarium-only PR waiting forever. And the
copied checks banned emojis, which ADR 43 asks for in state strings and which are welcome in this repo's PRs.

## Decision

**The ruleset** is `.github/rulesets/main.json`, in the REST rulesets format, applied and kept in step by
`tools/ci/apply-ruleset.sh` (finds the ruleset by name, PUT if it exists, POST if not, then reads it back, then lists
the open PRs whose head commit lacks a run of a required check; `--dry-run` only reads, the PR check included). On the default branch: changes arrive by pull request with **0 approvals**, every review thread resolved,
merge commit or squash only, the three required checks below, no force push, no deletion, no bypass actors. The same
script sets the repository's merge settings: merge commits and squash on, rebase off, the branch deleted on merge, and
the commit title and message taken from the PR's title and body.

**Required checks: `Quality gates + build`, `pr-quality` and `Gate (privacy, lint, types, unit, e2e)`** (Aerarium's
gate, in `aerarium.yml`), each the job's `name`, which is the check-run name GitHub reports. Aerarium's gate is
required so a red one blocks an Aerarium PR: it runs the privacy guard that keeps personal data out of this public repo
(Aerarium ADR 0004). The emulator job is not required: it is the flakiest thing in the pipeline and still decides
promotion to Latest, as before (ADR 202). Branches need not be up to date with
main before merging (`strict_required_status_checks_policy: false`): with ~18-minute builds and merges in sequence, a
strict policy would re-run every waiting PR after each merge; main's own run tests the merged result, as it did before.

**A required check always reports.** `ci.yml` has no path filter on `pull_request`. A first job, `What changed (Totum)`,
lists the PR's files (`tools/ci/changed-areas.sh`, the one place that says what counts as Aerarium; the pre-push hook
uses it too). A renamed file counts under its old path as well as its new one (the API's `previous_filename`; the hook
lists both with `git diff --no-renames`), so moving a file out of `aerarium/` still runs Aerarium's gate. Every other
job runs with `if: !cancelled() && needs.changes.outputs.totum != 'false'`. A job skipped by `if:`
counts as passing, so an Aerarium-only PR gets `Quality gates + build` as skipped and can merge. The job fails open:
not a PR, an unreadable file list, an empty one or one at the API's 3000-file cap all mean "run everything", and the
`!= 'false'` test runs the work even when the `changes` job itself failed. Pushes to main keep their path filters, so an
Aerarium-only merge still builds and releases no APK. `aerarium.yml` does the same in its own `What changed (Aerarium)`
job (the two names differ so a PR's checks list tells them apart) with its own output (`gate` runs
with `!cancelled() && needs.changes.outputs.aerarium != 'false'`), so a Totum-only PR gets the Aerarium gate as
skipped, which passes, and every PR of either kind gets all three checks. Its push trigger is limited to main (pull
requests now cover branches). Preflight check 18 fails when a required check names no
job, or names one whose workflow filters pull requests by path or leaves out an event type.

**`pr-quality`** (`.github/workflows/pr-quality.yml`, `tools/ci/pr_quality.py`) runs on `pull_request` including
`edited`, one concurrency group per PR. It checks: the title is a Conventional Commit (it becomes the merge commit's
subject, so a line of the release notes), or GitHub's own `Revert "<title>"` that the Revert button writes, accepted
as it comes so undoing a merge never needs a retyped title; the description has at least 40 characters of its own, where the template's
headings, comments and checklist lines (ticked or not) count for nothing; no tracked file over 5 MB, except the bundled
`libffmpeg.so` and `libffprobe.so` per ABI (CLAUDE.md, Architecture), which are allow-listed by name with a 10 MB
ceiling of their own rather than by raising the limit; no keystore, secret or local config file name (the emulator's
`youtube_account.xml` added to the copied list, hard stop 5); every YAML file parses; every relative markdown link
resolves. Emojis are not checked. Preflight check 17 runs the file checks before a push. A PR template and
`CODEOWNERS` (`* @dewijones92`) come with it.

**Merging.** Claude merges its own PR once the required checks are green; no approval is needed. **The default is a
merge commit** (`gh pr merge --merge`): this repo's history is per-commit merges ("Merge F7: …"), and a builder's small
commits keep `git bisect` useful. Squash is for a PR whose commits are noise (fix-ups of one change). The merge commit's
subject is the PR title.

**Renovate keeps merging its own PRs** (`platformAutomerge: false`). With required checks, GitHub's auto-merge would
now wait, but only for the three required checks; Renovate's own automerge waits for every check on the PR, the emulator
job and the offline YouTube and SponsorBlock checks included, which is the bar ADR 41 set.

**How a session works now** (CLAUDE.md): a branch per feature, a PR, watch the PR's checks to the end, merge when
green, then watch main's CI and the release as before. Merges are pushes to main, so the ~20-minute spacing of hard
stop 3 applies to merges.

**Not copied:** the emoji checks (ADR 43); Dependabot (Renovate does this, ADR 41); issue forms, because the backlog
is `docs/todos/` and reports come from the phone's diagnostics, not GitHub issues.

## Consequences

- Every change runs CI twice: on its PR and again on main after the merge, the emulator job included. The repo is
  public, so standard runners cost nothing, but a change takes a PR run (~18 min to the required checks) plus main's run
  before its release. A PR run publishes nothing; only main's does.
- A red Aerarium gate blocks an Aerarium PR, and a PR touching both apps needs both gates green. A Totum-only PR
  waits only for the short `What changed (Aerarium)` job before its Aerarium gate is skipped.
- The check names are coupled to job names: renaming any of the three jobs' `name` without the ruleset would leave
  every PR waiting. Preflight check 18 catches that before a push.
- `What changed (Totum)` and `What changed (Aerarium)` each add a short job (~15 s) before their workflow's other jobs.
  Neither is a required check, so renaming them touches no ruleset; `promote-release.py` reads job ids (`changes`),
  not names.
- `changed-areas.sh` decides what every required check runs, so it has its own test, `changed_areas_test.py` (13: each
  app alone, both, a rename out of and into `aerarium/`, a move inside it, a path with spaces, lines that name no file
  running everything (the script falls back whenever non-blank input yields neither area), no files needing no area;
  and through a stand-in `gh`: the file list is asked for with the old names, and an unreadable or empty list, or no
  PR, runs everything). What it cannot test is `gh`'s own evaluation of the `--jq` filter; the test pins the filter's
  text instead. `apply-ruleset.sh`'s open-PR check has no test: it is read-only `gh` calls, run by hand with
  `--dry-run`.
- `CODEOWNERS` asks Dewi to review every PR; no review is required, so it is a notification, not a gate.
- Two links to renamed ADRs (75 and 108) were broken when the link check was written, and are fixed in the same change.

## Amendment, 18 Dec 2026: CodeRabbit reviews every PR, and `AI review` gates the merge

Dewi asked for a free AI reviewer on PRs (*"is there free github or sumin ai pr gate thing we can add to the repo???"*)
and, after the options were laid out, chose CodeRabbit (*"add code rabbit then please, use sensible conig etc"*). It is
free for public repos. The configuration is `.coderabbit.yaml` (Claude's call, checked against CodeRabbit's published
schema):

- **A fourth required check, `AI review`, says CodeRabbit has reviewed the PR's current head** (Dewi: *"gated the
  PR"*). `.github/workflows/ai-review.yml` runs `tools/ci/ai_review_gate.py`, which sets the commit status `AI review`
  on the head commit:
  - **success** when a `coderabbitai[bot]` review has `commit_id` equal to the head, or a `CodeRabbit` check run (app
    `coderabbitai`) on the head concluded `success` and its output says "Review completed" or "Finished" (with nothing
    to say, CodeRabbit may post no review at all; on #70 the check's title was "Finished");
  - **pending** while a CodeRabbit check run on the head is still going;
  - **failure** otherwise, with the description "CodeRabbit has not reviewed <sha>: comment @coderabbitai review on the
    PR". A review of an older commit does not count, so every push needs a new review;
  - **success for Renovate's PRs** (`renovate[bot]`), which ADR 41 automerges on green checks and CodeRabbit skips;
  - **success when every file the PR changes is filtered out** by a `!` entry of `reviews.path_filters` (the Gradle
    wrapper, the bundled ffmpeg binaries, `pnpm-lock.yaml`, the CPD baseline): CodeRabbit then says "No files to
    review" and posts no review and no "Review completed", so without this such a PR would fail for ever (a peer
    repo hit it). The filters are read from `.coderabbit.yaml` at the PR's **base** commit through the contents API,
    so a PR cannot widen its own exclusions; no file there means nothing is filtered, and a PR listing no files is
    not taken as filtered. The globs are matched as minimatch does (`*` within a directory, `**` across them, a
    leading `**/` also at the top level), and the log names each file with the pattern that excluded it.
    It is checked only when the answer would otherwise be failure, so it costs two calls only then.
  It runs on `pull_request` (opened, synchronize, reopened, ready_for_review), on `pull_request_review` (submitted),
  on `check_run` (completed; only CodeRabbit's, filtered in the job's `if:` and again in the script, so a CodeRabbit
  check finishing re-judges the PR with nobody re-running anything), and by `workflow_dispatch` with a PR number. Every
  decision is logged with its inputs (`dewidebug ai-review: …`: the head, the author, CodeRabbit's reviews and the
  commits they were on, its check runs with status, conclusion and title).
- **Why a commit status and not the job's own check:** CodeRabbit's own check run, `CodeRabbit`, concludes `skipped`
  when it does not review, and GitHub counts a skipped required check as passed, so requiring it would gate nothing.
  The gate's job cannot be the check either: under `check_run` a job's check does not land on the PR's head
  (`GITHUB_SHA` is the default branch there); a peer repo found a `pull_request_review` run's check did land on the
  head, but the `check_run` case alone rules the job's own check out. So the job posts
  `POST /repos/{owner}/{repo}/statuses/{head}` with `statuses: write`, and the job itself is named "Set the AI review
  status": a job named `AI review` would put its own green check on the head and satisfy the rule whatever the status
  said. The context is declared once, as the workflow's `env: COMMIT_STATUS_CONTEXT`, which preflight check 18 reads to
  know who posts it. The job succeeds whatever the status says; it fails only when an API call fails.
- **Under 10 stars CodeRabbit does not review by itself.** This repo has 1, so CodeRabbit's PR comment says auto
  reviews are off and its check concludes `skipped`. Someone has to ask: **the orchestrator comments
  `@coderabbitai review` on every PR it opens and after every push to one**, or Dewi ticks "Trigger review" in
  CodeRabbit's comment. It answers in about 30 seconds and reviews in a few minutes; its check finishing sets the
  status. Its inline comments are review threads, and the ruleset requires threads resolved, so they must be answered
  or resolved before the merge, as a person's would. Its own status stays off (`fail_commit_status: false`).
- **Fork PRs get no status:** their token is read-only, so the gate logs the decision and posts nothing, and the PR
  waits for `AI review` until Dewi merges it another way. Acceptable for a personal repo with no outside contributors.
- **A PR can change the gate's script** (the job runs the checked-out PR's copy on `pull_request`). Accepted: only
  Dewi and Claude push branches here, and a change to it is reviewed like any other.
- `chill` profile, British English, no poem or sequence diagrams; drafts reviewed too, because PRs here open as drafts.
- Renovate's PRs are skipped by author (`auto_review.ignore_usernames: ["renovate[bot]"]`), which replaced the first
  draft's title keywords (`chore(deps)`, `fix(deps)`) after CodeRabbit's own finding on #70.
- It reads `CLAUDE.md` and `AGENTS.md` (both apps) as its guidelines, with per-path notes for Kotlin, tests, ADRs,
  docs, `server/` and workflows. It is told never to ask for code comments, which the repo forbids.
- Its detekt, markdownlint and LanguageTool runs are off (CI runs detekt with the repo's own config; the other two
  would comment on prose style); shellcheck, actionlint, gitleaks, ruff and yamllint are on.
- The CodeRabbit GitHub app is installed on the repo (seen on 18 Dec 2026). `AI review` joins the required checks in
  `.github/rulesets/main.json`, applied with `tools/ci/apply-ruleset.sh` after this change merges; its open-PR report
  now reads commit statuses as well as check runs, so it does not call `AI review` missing on a PR that has it. An open
  PR gets the status on its next push, or by `gh workflow run ai-review.yml -f pr=<number>`.
- Tests: `tools/ci/ai_review_gate_test.py` (a fake `gh`; every rule and event above) and
  `tools/ci/preflight_required_checks_test.py` (a required commit status and who posts it).
