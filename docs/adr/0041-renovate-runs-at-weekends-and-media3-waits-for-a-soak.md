---
title: Renovate runs at weekends, merges only its own green PRs, and Media3 waits for a soak
in_short: Who updates the dependencies, when, and which updates wait for a person
kind: adr
status: accepted
updated: 2026-12-24
---

# 41. Renovate runs at weekends, merges only its own green PRs, and Media3 waits for a soak

- Status: Accepted
- Date: 2026-10-14

## Context

Dewi, 2026-10-14: *"auto update deps in this repo??? with automated merging on github??"*. Renovate (the
hosted Mend app, `renovate.json`) had been installed since 2026-07-13 with auto-merge for patch and minor
updates, and had **never opened a pull request**: the Dependency Dashboard (issue #1) listed nine updates
"Awaiting Schedule". The schedule was `before 6am on monday`, a six-hour window the hosted app's runs kept
missing (its last run before this was a Monday at 17:57 UTC).

`main` has no branch protection and GitHub's auto-merge is off. Every merge to `main` publishes an APK to
Dewi's phone.

## Decision

- `schedule: every weekend`, so a run cannot miss the window, and dependency builds land at most once a week.
- `platformAutomerge: false`: Renovate merges a PR itself, after its checks pass. GitHub's own auto-merge
  would not wait for CI on an unprotected branch. (Amended 2026-12-17, [ADR 248](0248-changes-reach-main-by-pull-request-with-required-checks-that-always-report-and-claude-merges-its-own-green-prs.md):
  main now has required checks, so GitHub's auto-merge would wait, but only for those three; Renovate's own merge
  still waits for every check, the emulator job included, so it stays off.)
- **Media3 is its own group, never auto-merged, labelled `needs-soak`**: it is the playback engine, and a
  playback change ships only after a soak against the build before it (CLAUDE.md).
- Kept: Kotlin + KSP, AGP, Chaquopy, FFmpeg and QuickJS are held for review; majors are never auto-merged.

## Consequences

- The nine waiting updates are opened by ticking "Create all awaiting schedule PRs" on the dashboard after
  this lands.
- An auto-merged bump arrives as an ordinary release, so its effect shows in the next diagnostics report
  like any other change.

## The policy, decided (2026-10-28)

Dewi, 2026-10-28: *"decide now what the policy is"*: either a dependency merges by itself, or it waits to be looked
at, and nothing sits in between.

**Third-party actions are named by commit** (amended 2026-12-24): `owner/action@<40 hex> # v1.2.3` in every workflow, so what
runs changes only through a pull request that CI has checked. Renovate reads the version in the comment and moves both, under
the same rule as below. GitHub's own `actions/*` keep their major tag, and this owner's shared rules follow their `main`, as they
are meant to. Preflight check 19 fails on any other.

| Kind | What happens |
|---|---|
| Patch and minor updates of libraries, GitHub Actions, the Pi's Python packages and Docker images | Merged by Renovate once 3 days old and every CI check is green |
| A security fix (Renovate's vulnerability alerts) | Raised at once, any day, without the 3-day age, and merged on green CI |
| Majors, Kotlin + KSP, AGP, Chaquopy (`needs-review`), Media3 (`needs-soak`), FFmpeg and QuickJS (`needs-manual-rebuild`) | Held, with that label |

**Held PRs are looked at at the start of every batch**, and each one is landed (with the soak or rebuild its label
asks for) or closed with the reason; none waits longer than a batch. On 2026-10-28 Kotlin + KSP had waited since
2026-10-17, and two green minor PRs (fastapi, uvicorn) had not merged by themselves: the dashboard had not been
updated since 2026-10-24 15:52, so the hosted app had apparently not run since, which nothing here can see. Six
more updates were rate-limited by `prConcurrentLimit: 5`, now 10.

## Amendment, 24 Dec 2026: Media3's soak runs on GitHub

Dewi, 2026-12-24: work that GitHub's computers can do is not left for the laptop. A `needs-soak` update to the player is now
soaked by `player-soak.yml`, started by hand ([how, and how to read it](../how-to/soak.md)).

- **It proves** that the player behaves as it did on the build before: first sound and picture, seeks, stalls, a weak and a lost
  link, long pauses, the picture off and back, hand-overs with gapless off and on, silence skipping to the last pause of an item,
  speed changes, and an hour unattended without a crash, an ANR or growing memory.
- **It does not prove** anything about YouTube, a phone's own hardware decoders, sound as it is heard, Bluetooth or a real TV. A
  change to extraction or resolving still needs the soak on `totum-api35`.
- **It plays our own files, with no way out to the internet.** YouTube is likely to refuse a data centre's address, the polite-client
  rules count there too, and the repository is public, so the sign-in stays off GitHub.
- **It is not a pull request check.** It takes about an hour and a half on four emulators, and few changes touch the player.
