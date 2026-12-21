---
title: Changes reach main by pull request, with required checks that always report, and Claude merges its own green PRs
kind: adr
status: accepted
updated: 2026-12-18
---

# 248. Changes reach main by pull request, with required checks that always report, and Claude merges its own green PRs

- Status: Accepted, and **enforced**: the ruleset is active on GitHub (ruleset 29841285, applied 17 Dec 2026 at 19:17
  with the first three required checks; `AI review` joins it when the amendment below is applied). **Applying a change
  to `main.json`, in this order:** (1) merge the change to main first, with any workflow a new required check needs,
  or every PR waits for a check nothing posts; (2) `tools/ci/apply-ruleset.sh --dry-run`, then
  `tools/ci/apply-ruleset.sh`; (3) read its last lines: it lists every open PR (`gh api …/pulls?state=open`) and warns
  about any whose head commit has no check run or commit status for one of the required checks (read-only calls);
  (4) push to each PR it warns about, or close and reopen it, so the PR's workflows run under the new triggers, and run
  the dry run again until it warns about none.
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
merge commit or squash only, the required checks below (four, with the amendment's `AI review`), no force push, no deletion, no bypass actors. The same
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
skipped, which passes, and every PR of either kind gets all three of these checks (and `AI review`, below). Its push trigger is limited to main (pull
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
now wait, but only for the required checks; Renovate's own automerge waits for every check on the PR, the emulator
job and the offline YouTube and SponsorBlock checks included, which is the bar ADR 41 set.

**How a session works now** (CLAUDE.md): a branch per feature, a PR, `@coderabbitai review` commented once its head is
final (the amendment below), watch the PR's checks to the end, merge when green, then watch main's CI and the release
as before. Merges are pushes to main, so the ~20-minute spacing of hard
stop 3 applies to merges.

**Not copied:** the emoji checks (ADR 43); Dependabot (Renovate does this, ADR 41); issue forms, because the backlog
is `docs/todos/` and reports come from the phone's diagnostics, not GitHub issues.

## Consequences

- Every change runs CI twice: on its PR and again on main after the merge, the emulator job included. The repo is
  public, so standard runners cost nothing, but a change takes a PR run (~18 min to the required checks) plus main's run
  before its release. A PR run publishes nothing; only main's does.
- A red Aerarium gate blocks an Aerarium PR, and a PR touching both apps needs both gates green. A Totum-only PR
  waits only for the short `What changed (Aerarium)` job before its Aerarium gate is skipped.
- The check names are coupled to job names: renaming any of the required checks' jobs' `name` without the ruleset
  would leave every PR waiting, as would renaming `AI review`'s `COMMIT_STATUS_CONTEXT`. Preflight check 18 catches
  that before a push.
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
  - **success**, first and mainly, when CodeRabbit's own check run on the head (named `CodeRabbit`, app slug
    `coderabbitai`) concluded `success` and its summary contains "Review completed". On #70 a good run read title
    "Finished", summary "Result: Success - Review completed"; a skipped one says "Review skipped" and a rate-limited one
    concludes `neutral` with "Review rate limited", and neither counts whatever else its text says. The title alone
    ("Finished") no longer counts (round 2 of #70's review; the first version accepted it);
  - **success** too when a review by exactly `coderabbitai[bot]` has `commit_id` equal to the head **and** its body
    carries both of CodeRabbit's full-review markers, `<!-- actionable-findings-layout:v1 -->` and "## Review comments"
    (both were in its real review of #70). With `chat.auto_reply` on, a CodeRabbit reply in a thread after a push may
    come wrapped in a COMMENTED review stamped with the new head; it lacks the markers and so never counts. The first
    version counted any review on the head; the Sonnet review of #70 flagged it as unverified, so it now fails safe;
  - **pending** while a CodeRabbit check run on the head is still going (`check_run` `created` as well as `completed`
    triggers the gate, so a run that has just started shows as pending, not failure), but only for 30 minutes from its
    `started_at` (`created_at` when it has not started; `AI_REVIEW_PENDING_MINUTES`). An older unfinished run, or one
    with no readable time, is taken as abandoned, ignored and logged, so it cannot hold the status at pending for ever
    (round 3 of #70's review; the 30 minutes are Claude's call);
  - **failure** otherwise, with the description "CodeRabbit has not reviewed <sha>: comment @coderabbitai review on the
    PR". A review of an older commit does not count, so every push needs a new review;
  - **success for Renovate's PRs**, which ADR 41 automerges on green checks and CodeRabbit skips, only when the author
    is `renovate[bot]` **and** every commit on the PR (`pulls/<n>/commits`, paged) is authored by `renovate[bot]`: a
    commit by anyone else pushed onto a Renovate branch needs a review like any other change. GitHub lists at most
    250 commits there, so the number read must also equal the PR's own `commits` total (from the PR the gate already
    reads); when they differ, or the PR gives no total, the unread commits cannot be checked and there is no
    exemption (round 4 of #70's review, from CodeRabbit's findings relayed by the orchestrator, as are the plain
    dispatch number and the case rule below; treating a missing total as a difference is Claude's call);
  - **success when every file the PR changes is filtered out** by a `!` entry of `reviews.path_filters` (the Gradle
    wrapper, the bundled ffmpeg binaries, `pnpm-lock.yaml`, the CPD baseline): CodeRabbit then says "No files to
    review" and posts no review and no "Review completed", so without this such a PR would fail for ever (a peer
    repo hit it). The filters are read from `.coderabbit.yaml` at the PR's **base** commit through the contents API,
    so a PR that only edits `.coderabbit.yaml` cannot widen its own exclusions. That is a process guard for a repo with
    one owner, not a security boundary: on `pull_request` the PR's own copy of the gate script and the workflow run,
    so a PR can change what reads the config ("A PR can change the gate's script", below). No file there means nothing is filtered, and a PR
    listing no files is
    not taken as filtered, nor is one listing 1000 files or more (the most the script reads). The globs are matched as
    minimatch does for `*` (within a directory), `**` (across them, a leading `**/` also at the top level) and `?`;
    braces, character classes, negation inside a pattern and dotfile rules are not supported, and a pattern matches
    the whole path, never a base name alone, so the `!` entries are kept to the plain forms. The log names each file
    with the pattern that excluded it. It is checked only when the answer would otherwise be failure, so it costs two
    calls only then.
  It runs on `pull_request` (opened, edited, synchronize, reopened, ready_for_review; `edited` from the second
  amendment below), on `pull_request_review` (submitted),
  on `check_run` (created and completed; only CodeRabbit's, filtered in the job's `if:` and again in the script, so a
  CodeRabbit check starting or finishing re-judges the PR with nobody re-running anything), and by `workflow_dispatch`
  with a PR number. That number must be written plainly (digits only, no sign, space or leading zero:
  `number == str(int(number))`), or the job logs why and exits 2 before reading or posting anything, because the
  concurrency group is built from the raw text and `ai-review-007` would not queue behind `ai-review-7`. Every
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
  know who posts it; the check also requires the posting job to be granted `statuses: write` (top-level or job-level
  `permissions`, the job's own block replacing the workflow's) and to have no `if:` that could skip a `pull_request`
  run (none, or one opening `github.event_name != '<another event>' ||`, as the gate's does). The job succeeds
  whatever the status says; it fails only when an API call fails, or with exit 2 on a setting or a dispatch number it
  cannot use. Preflight compares the event named in that opening without regard to case, as GitHub compares strings,
  so `github.event_name != 'PULL_REQUEST' ||` is caught.
- **Under 10 stars CodeRabbit does not review by itself.** This repo has 1, so CodeRabbit's PR comment says auto
  reviews are off and its check concludes `skipped`. Someone has to ask: **the orchestrator comments
  `@coderabbitai review` on every PR it opens and after every push to one**, or Dewi ticks "Trigger review" in
  CodeRabbit's comment. It answers in about 30 seconds and reviews in a few minutes; its check finishing sets the
  status. Its inline comments are review threads, and the ruleset requires threads resolved, so they must be answered
  or resolved before the merge, as a person's would. Its own status stays off (`fail_commit_status: false`).
- **Throughput: about one review an hour.** On the free tier under 10 stars CodeRabbit is rate-limited to roughly one
  review an hour for this repo, so a finding, its fix and the re-review take two hours or more. That, not hard stop
  3's ~20 minutes between merges, is now the pace limit on landing changes: batch fixes into one push before asking
  for the re-review.
- **Stacked PRs are reviewed too:** `auto_review.base_branches: [".*"]`, so a PR based on another feature branch (#72
  on `feat/pi-updates-itself`) is not "disabled for this base branch".
- **The escape hatch is Dewi's alone** (the orchestrator's call in round 2 of #70's review). `bypass_actors` stays
  `[]`: anything Claude could bypass, it would be bypassing as Dewi, so a bypass would gate nothing. For an urgent revert, or when CodeRabbit is down or its quota blocks an urgent
  fix, **Dewi** drops `AI review` from `.github/rulesets/main.json` temporarily and applies it with
  `tools/ci/apply-ruleset.sh`, merges, then puts it back and applies again the same day. No session does this on its
  own; it asks Dewi.
- **Fork PRs get no status:** their token is read-only, so the gate logs the decision and posts nothing, and the PR
  cannot pass until Dewi relaxes the ruleset (the escape hatch above). Acceptable for a personal repo with no outside
  contributors.
- **A PR can change the gate's script** (the job runs the checked-out PR's copy on `pull_request`). Accepted: only
  Dewi and Claude push branches here, and a change to it is reviewed like any other. So none of the gate's rules,
  the base-commit config read included, is a security boundary; together they are a process guard for a one-owner repo.
- **Recovery:** if the status is stuck at pending, judge the PR again with `gh workflow run ai-review.yml -f pr=<n>`:
  an abandoned CodeRabbit run sends no event, so nothing re-runs the gate on its own, and the run that posted pending
  did not fail, so `gh run rerun --failed` finds nothing. The 30-minute bound applies once the gate runs again. If a
  gate run failed on an API error, `gh run rerun <id> --failed`. Or comment `@coderabbitai review` on the PR again.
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
- Tests: `tools/ci/ai_review_gate_test.py` (a fake `gh`; every rule and event above, including a reply-like review on
  the head, skipped and rate-limited runs whose text says "Review completed", 1000 listed files, a look-alike login and
  a Renovate PR carrying another author's commit) and `tools/ci/preflight_required_checks_test.py` (a required commit
  status, who posts it, its `statuses: write` and its job's `if:`).

## Amendment, 18 Dec 2026 (later): the gate guards against shared heads and races

The same gate went into Dewi's AR repo (`outdoor-ar-poc` PR #20, its ADR 0006), where CodeRabbit's reviews of it found
holes that Totum's copy has too. They are fixed here the same way:

- **No exemption while another open PR shares the head commit.** The status belongs to the commit, not the PR, so a
  Renovate or path-filter exemption judged on one PR's diff would also turn a second PR on the same commit green.
  Such a PR needs a real CodeRabbit review. The open PRs on the head are every open PR (`pulls?state=open`, read to
  the last page) with the same head SHA and another number; `commits/<head>/pulls` is not used because it leaves open
  PRs out once the commit is on the default branch (CodeRabbit on totum #74). They are listed again just before an
  exemption's success is posted, and the exemption is withdrawn if one has appeared. They are listed once more just
  after it is posted, and the unexempted verdict is posted over the success if one has appeared (CodeRabbit on totum
  #74: a peer's own run posting failure in between was otherwise overwritten by the success). If that last listing or
  the post over it fails, the success stays up, so the job fails with an `::error::` that says so, never the usual
  "left pending" message.
- **Renovate's commits must end at the head**: the last commit read must be the PR's head commit, so a commit list
  read from another revision of the PR earns no exemption.
- **Pending first.** Every run posts pending ("Judging whether CodeRabbit has reviewed <sha>") on the head before
  judging. When the event names the head (`pull_request`, `pull_request_review`, or a CodeRabbit `check_run` that lists
  the PR from this repo) it goes up before any read; for a dispatch, or a CodeRabbit check that names no PR, just after
  the PR is read, so a failure of that first read leaves the previous status. After pending is up, a run that fails
  part-way, or hits an API error, leaves pending rather than an earlier success, except for a failure after an
  exemption's success is posted (above). If posting pending itself fails, the
  job fails and the previous status stays. A fork PR gets no pending, as it gets no verdict. When the PR has left the
  head the event named, its current head gets pending straight after the PR is read, before anything else (CodeRabbit
  on per-chordas #20: looking up peers first let a failed lookup leave an earlier success on the current head). The
  open PRs still on the event's head are then judged again, so a late event cannot strand them at pending; that
  judgement, made on another PR's run, never posts an exemption (only a review's success, pending or failure), because
  a peer that retargets after its final read could otherwise get a stale exemption over its own run's failure. Its
  own runs post the exemption, or a dispatch. Every attempt keeps the event's head, so a PR that leaves it after its
  first read still has those peers judged, and when only the final reread of an attempt sees the PR leave it (or
  close), the peers still there are collected then, so the last attempt cannot strand them (CodeRabbit on totum #74).
- **Judged again when the PR moved.** The PR is read again just before the verdict is posted; when its head or base
  moved meanwhile, nothing is posted for what was read, the head it moved to gets pending, and the PR is judged again,
  up to three attempts in all. A base can move without any event this workflow hears, so this retry is what settles
  it. A PR still moving after three attempts keeps its pending on the head it moved to (CodeRabbit on totum #74: the
  last attempt left that head with no status), and the log gives `gh workflow run ai-review.yml -f pr=<n>`.
- **`edited` re-runs the gate**, so retargeting a PR judges its files against the new base's filters (a title or
  description edit re-posts the same answer).
- **A renamed file counts under both paths**: a rename is filtered out only when its new and its previous path
  (`previous_filename`) are both excluded, so moving a reviewed file into an excluded path still needs a review.
- **Reviews are read to the last page** (no 1000-review cap), so a full review after a long thread is still found.

Accepted residual risks (single-maintainer repo; the per-PR check run that would close them was not adopted):

- A posted status has no expiry and names no base. A retarget re-runs the gate through `edited`, but a later change
  to the base branch's `path_filters` does not re-judge PRs already exempted under the old ones: such a change is
  itself a reviewed PR, and a dispatch re-judges any PR.
- A second PR opened on a head that already shows an exemption's success shows that success until its own gate run,
  seconds later, posts pending and then failure for both.
- Runs for different PRs on the same commit are not serialised, and the commit status API has no compare-and-set, so
  a peer's own non-green verdict posted between this run's last check and its exemption's success is overwritten by
  that success. The check just after the post then finds the peer and posts the unexempted verdict over it, but a
  peer the open-PR list does not show yet, or a failed check or post there (which fails the job with an `::error::`),
  leaves the success up until the peer's next event or a dispatch; a PR that merges in that gap merged unreviewed
  (CodeRabbit on totum #74, accepted: closing it needs compare-and-set or a per-PR check run). A PR retargeted and
  retargeted back within one run's reads could be judged on the in-between diff, but each retarget queues a run for
  the same PR behind this one, and the last judges the final state. When a CodeRabbit check names no PR, its run is
  grouped by commit rather than PR number, so it can overlap the PR's own run; the PR's next event, or a dispatch,
  re-judges it.
- Peer recovery is fail-closed, not complete: a peer left pending on the event's head stays pending if a later read
  fails, or if a PR the same run already judged is made pending again by another PR's stale event;
  `gh workflow run ai-review.yml -f pr=<n>` for that peer settles it.
- Peer recovery judges a peer at its current head, not the event's head it was found on, so a peer that has moved on
  and already had an exemption's success posted on its new head by its own run can be set to pending and then failure
  there (CodeRabbit on totum #74). Fails closed; the peer's next event or a dispatch restores the exemption.
- Closing the last other open PR on a head does not re-judge the PR left on it, so a PR refused an exemption only
  because the head was shared stays at failure, and Renovate does not merge it, until its next event or a dispatch
  (CodeRabbit on totum #74). Fails closed.
- Tests: `tools/ci/ai_review_gate_test.py` grew from 40 to 71 (shared heads for both exemptions, the withdrawal and
  the success posted over when a peer appears as it is posted, a failed post-over or check after it failing the job
  with an `::error::`, an open peer found when the head is on the default branch and after 1000 other open PRs,
  peers collected when only the last reread sees the PR leave, the current head pending before the peer lookup, no
  exemption posted on another PR's run, commits not ending at the head, a non-Renovate bot, more than 1000 reviews,
  renames both ways, pending before any read and none for a fork, a stale event re-judging the stranded PR, also when
  the PR leaves the event's head on a later attempt, a PR that moves once, one that keeps moving and one whose last
  attempt moves it to a new head, an edit judged against the new base, and an API error leaving pending where an
  exemption would have been green).
