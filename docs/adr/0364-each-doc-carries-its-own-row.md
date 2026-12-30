---
title: Each doc carries its own row, and a script prints the tables
in_short: Where the row of an ADR, a decision, a todo or a test goes (its own file), and how to find an old one
kind: adr
status: accepted
updated: 2026-12-30
---

# 364. Each doc carries its own row, and a script prints the tables

- Status: Accepted
- Date: 2026-12-30
- Amends: [ADR 1](0001-record-decisions-as-adrs.md) and [ADR 199](0199-claude-md-holds-the-rules-and-the-decisions-table-lives-in-docs.md)
  (a new decision gets no row in `docs/decisions.md`)
- Decided by Claude.

## Context

Several pull requests are open at the same time, and almost every one added a row to the same tables, at the same place. Git
cannot merge two of those by itself. Of the 130 last merges of main into a branch, 71 clashed. In 44 of them the only clash was
in docs: `docs/adr/_index.md` 41 times, `docs/decisions.md` 23 times, `docs/tests/_index.md` 15 times. Both rows were right each
time. Such a clash costs a merge by hand, a push and a whole round of CI, and #250 alone caused it in three of the five pull
requests that were open.

## Decision

- **A row lives in the file it is about.** ADRs and todos already had a title and a status in their front matter. A new one also
  says `in_short`: the question that it answers, on one line of at most 240 characters. A decision is the `in_short` of its ADR,
  or a file in `docs/decisions/` when it is too small for one. The tests of one change are one short file in `docs/tests/`.
- **`tools/docs/index.py` prints the tables** and answers `find <words>` over all docs, the old rows and `CLAUDE.md`. Nothing
  that it prints is kept in a file, so nothing can be out of date and nobody keeps a list.
- **The old tables stay**, with their rows, and are searched as before. They get no new rows. Correcting one is fine.
- **Preflight check 25** holds this: complete front matter for a file without an old row, no ADR number twice, and no more rows
  in an old table than the commit before had. The last one only warns until 2027-01-03, so that the pull requests that were open
  on the day of this ADR can land, and it always only warns on main, where red would hold up a release. Aerarium has the same script and the same rule.
- **`docs/features/_index.md` keeps its table.** It got a row in 27 of the last 156 merges, against 136 for the tests.
- **Old files are not filled in.** Only the ADRs of the seams that `CLAUDE.md` names got an `in_short`.

## Consequences

- One ADR number can now be taken twice without a clash in git. `index.py next` gives a number that no pushed branch holds, and
  `index.py check --open` names two open pull requests, or one and main, that hold the same one. Preflight sees it only once
  both files are in one tree, so whoever merges runs `check --open` first.
- On GitHub's web page there is no table of the new rows, only the folder's list of files with their long names.
- `find` counts words. It knows no synonyms, so an `in_short` in everyday words is what makes a file easy to find.
- Preflight no longer compares a todo's old row with its file: the script shows the status of the file.
