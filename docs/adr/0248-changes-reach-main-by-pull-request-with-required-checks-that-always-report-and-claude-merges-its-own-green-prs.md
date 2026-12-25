---
title: Changes reach main by pull request, with required checks that always report, and Claude merges its own green PRs
kind: adr
status: accepted
updated: 2026-12-25
---

# 248. Changes reach main by pull request, with required checks that always report, and Claude merges its own green PRs

- Status: Accepted; rewritten short on 2026-12-23 (the long version is in this file's history)
- Date: 2026-12-17
- Extends: [ADR 41](0041-renovate-runs-at-weekends-and-media3-waits-for-a-soak.md) (Renovate's automerge),
  [ADR 202](0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md) (the
  release channels), [Aerarium ADR 0001](../../aerarium/docs/adr/0001-a-second-app-in-the-totum-repo.md) (CI split by path)
- Decided with Dewi, who also added Aerarium's gate as a required check and asked for an AI review to gate the merge. The
  default merge method, keeping Renovate's own automerge and the fail-open `changes` jobs are Claude's call.

## Context

Every session pushed straight to `main`, and every push to main publishes a signed APK (ADR 202). A red build was found only
after it had become a release, and nothing stopped one session pushing over another's work.

## Decision

**The ruleset is a file**, `.github/rulesets/main.json`, applied by `tools/ci/apply-ruleset.sh` (ruleset 29841285 on GitHub).
On the default branch: changes by pull request with no approval needed, merge commit or squash only, no force push, no
deletion, nobody may bypass it, and four required checks:

| Required check | Comes from |
|---|---|
| `Quality gates + build` | `ci.yml` |
| `Gate (privacy, lint, types, unit, e2e)` | `aerarium.yml`. It runs the guard that keeps personal data out of this public repo |
| `pr-quality / pr-quality` | the shared rules, called by `pr-quality.yml` |
| `AI review` | a commit status set by the shared rules, called by `ai-review.yml` |

The last two count only when GitHub Actions reports them, so a status set by hand does not. The emulator job is not required:
it is the flakiest part of the pipeline, and it still decides promotion to Latest (ADR 202). A branch need not be up to date
with main, because with builds of about 18 minutes every merge would restart every waiting PR; main's own run tests the result.

**A required check always reports**, or a PR waits for it for ever:

- No workflow with a required check filters pull requests by path. A first job in `ci.yml` and in `aerarium.yml` asks `tools/ci/changed-areas.sh`, the
  one place that says what counts as Aerarium, and the other jobs skip when the PR does not touch their app. A job skipped by
  `if:` counts as passing. A renamed file counts under both its paths, the two install scripts both apps' jobs use count for
  both, and any doubt runs everything.
- That does not work for a job that calls a shared workflow (`uses:`): skipped, it reports under another name. Such a job has no
  `if:`.
- The names in the ruleset are job names, so renaming a job means changing the ruleset. Preflight check 18 fails before the push
  when a required check has no job, or its workflow could miss a pull request.

**Changing the ruleset, in this order:**

1. A new required check: merge the workflow that reports it to main first. A renamed one: the PR that renames it can never report
   the old name, so apply the new ruleset from its branch once its checks are green, then merge it at once.
2. `tools/ci/apply-ruleset.sh --dry-run`, then `tools/ci/apply-ruleset.sh`.
3. Read its last lines. They name every open PR whose latest commit lacks a required check. Push to it, or close and reopen it, and
   repeat the dry run until it names none.

**Merging.** Claude merges its own PR when the checks are green. The default is a merge commit (`gh pr merge --merge`): the
history stays per commit, so `git bisect` keeps a builder's small steps. Squash is for a PR whose commits are fix-ups of one
change. A merge is a push to main, so hard stop 3's spacing of about 20 minutes applies to merges.

**Renovate merges its own PRs** (`platformAutomerge: false`). GitHub's auto-merge would wait only for the required checks;
Renovate waits for every one, the emulator job included, which is the bar ADR 41 set.

**The escape hatch is Dewi's alone.** For an urgent revert, or when no review can be had, Dewi takes `AI review` out of
`main.json`, applies it, merges, puts it back and applies it again the same day. No session does this itself. Nobody is listed as
able to bypass the ruleset, because Claude acts as Dewi and could then bypass it too.

## Consequences

- Every change runs CI twice, on its PR and on main after the merge. Only main's run publishes.
- A red Aerarium gate blocks an Aerarium PR, and a PR that touches both apps needs both gates.
- `changed-areas.sh` decides what the required checks run, so it has its own tests. `apply-ruleset.sh` has none: run it with
  `--dry-run`.

## Amendment, 23 Dec 2026: the review, its gate and pr-quality come from the shared rules

- They now come from [semel-scriptum-ubique-valet](https://github.com/dewijones92/semel-scriptum-ubique-valet), shared by Dewi's
  repositories. Its README is the one description of them. This repo holds only the two workflow files that call it, and
  `.github/pr-quality.json` for the bundled ffmpeg and ffprobe, which may be up to 10 MB each.
- From 18 to 23 Dec 2026 CodeRabbit was the reviewer, with a gate of our own that waited for it. It allows about one review an
  hour, and the gate had been copied into three repositories. CodeRabbit may still comment. Nothing waits for it.
- The ruleset no longer asks for every review thread to be resolved. The shared gate blocks on threads a person started.
- Preflight check 17 still looks for secret names and files that are too big, because a later commit cannot take either out of a
  public history. It is the only check that knows `youtube_account.xml`, the emulator's sign-in. YAML and links wait for the PR.

## Amendment, 24 Dec 2026: what only main used to build is built on the pull requests that change it

The shrunk release APK and the Docker images were built only on main or on the Pi, so a break showed after the merge: Node 26
would have stopped Aerarium's deploy, because its image no longer carries corepack, with every check on the PR green.

- `ship-check.yml` runs on a PR that changes a Dockerfile or the pins it installs, the Gradle versions, the R8 rules, or
  Aerarium's Node or pnpm version. Each job compares the PR with its base and builds only what is affected: the R8 release (and
  that `FfmpegAudioDecoder.growOutputBuffer` is still in it), Aerarium's image (it must answer `/healthz`), the two `totum-cli`
  images (each service must answer `/health`), `totum-audio` and the crash sink (each must start what it holds).
- It has no secrets, uploads nothing and signs with the debug key only. The images are built on an arm64 runner, because
  everything they are for runs on the Pi.
- It is **not** a required check, so it may filter by path. Renovate still waits for it before it merges its own PRs.
- It is its own workflow, not a job in `ci.yml`, because everything there gates promotion to Latest (ADR 202) and this never runs
  on main.
- The `totum-cli` images take the command-line tool of the current Latest release, as the Pi does, not the one in the PR.

## Amendment, 25 Dec 2026: the torrent sound service meets its real ffmpeg on the pull requests that change it

- `totum-audio.yml` runs `server/totum-audio/real_ffmpeg_check.py` inside the service's own image, on a PR that changes
  `server/totum-audio/` or the workflow. Why the fake ffmpeg is not enough is in
  [ADR 287](0287-a-films-sound-that-runs-out-of-room-on-the-pi-goes-on-from-the-film.md).
- Like `ship-check.yml` it is on arm64, has no secrets and is **not** a required check. The container has no network: the
  films are tones made there, and the server they come from is a stand-in.
- **The service's tests and the sign-in service's ran twice in every CI run**, once in preflight and once more to name them for the
  review's evidence. Now preflight writes their names itself (`--evidence`), which takes 26 seconds off each run.
