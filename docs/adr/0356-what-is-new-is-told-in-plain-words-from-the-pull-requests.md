---
title: What is new is told in plain words, from the pull requests, on one card and one page
kind: adr
status: accepted
updated: 2026-12-30
---

# 356. What is new is told in plain words, from the pull requests, on one card and one page

- Status: Accepted (30 Dec 2026).
- Date: 2026-12-30
- Changes: [ADR 130](0130-update-from-the-banner-and-say-whats-new.md) (what the card says, and since when) and
  [ADR 202](0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md) (one more job before the release)

## Context

After an update the card listed the first lines of the commits of that one release. They are written for whoever builds Totum, and a phone that
skipped five releases saw only the last one's. Since 30 Dec 2026 every merged pull request gets a comment that tells the change in plain words:
how it was, how it is now, why, where to find it and what to try. The [shared rules](https://github.com/dewijones92/semel-scriptum-ubique-valet)
write it and can read it back (`plainWordsFrom`).

## Decision

- **A release carries a list, `whats-new.json`.** The job `whats-new` in `ci.yml` runs `tools/ci/whats-new.py`: the newest 200 changes, each with
  the version it first came in. It goes on from the list of the release before. A pull request without plain words is in it with its title, and is
  looked at again at the next releases. A change of Aerarium only is left out. The same words, as text, are the "What's new" of the release itself.
- **It never holds back a release.** Every step of the job may fail and has a time limit, so the job is always green. Without a usable list the
  release keeps its list of commits, and the run shows a warning.
- **One file for one version.** The app reads the list of the version it is, so nothing is told that this phone does not have. It is a file of the
  release and not a question to GitHub's API, which answers 60 an hour. A list that is on the phone already is not fetched again.
- **The card tells everything since the version this phone had before**: the 8 that come first, how many more there are, and how many nobody will
  notice. The newest day is first, and in a day what is new comes before what is repaired. An update in which there is nothing to notice shows no card.
- **One page, two ways to it.** 🗞️ What's new is a part ([ADR 342](0342-one-list-of-totums-parts-each-one-like-its-own-app.md)), and a tap on the
  version at the bottom of the Library opens the same page. It shows every change of the list by day. The row of a change is one composable, used by the
  card and the page: its title and how it is now, and a tap tells the rest.
- **Offline the page shows the last list it fetched**, and says why the newest did not come.
- **The words are data.** Anybody can write a comment on a public repository. Only the owner's comments with the hidden data of the shared rules are
  read; the app shows them as text, without links, without signs that turn the writing around, and cut at 1,200 characters each.
- **The card waits while the kid lock is on.** It is a window of its own and would lie over the locked screen.

"When" is in the comment and not in the app: whoever reads it there has the change already.

## Not chosen

- **The app asks GitHub for the comments itself.** Many requests from every phone, and nothing to show offline.
- **`promote` leaves this job out of what it waits for.** Then promotion has an exception to remember. A job that cannot be red needs none.
- **A summary of each week.** Useful once there are many changes: [todo](../todos/whats-new-by-the-week.md).

## Consequences

- A pull request has its words before it can be merged. One of the update bots has none, and is told by its title. Words that are
  missing when a release is made are looked for again at the next one. Words a list has stay as they are, also when they are written again later.
- The first list starts on 26 Dec 2026.
- Not to be tried before it is on main: the first real release with a list, and its promotion. A copy of both jobs ran on a branch, also with the
  script broken on purpose.
