---
title: Totum docs
kind: index
updated: 2026-12-25
---

# Totum documentation

Living documentation for Totum — the single Android app replacing PipePipe
(YouTube) and AntennaPod (podcasts) with one unified domain model. `CLAUDE.md`
(repo root) holds the binding rules and quality bar; these docs hold the decisions, the
procedures and the detail, and keep them current.

## Layout

| Dir | What | Convention |
|---|---|---|
| [`spec.md`](spec.md) | What Totum IS, and the invariants of its core loop | one file |
| [`architecture.md`](architecture.md) | The unified seams + module map | one file |
| [`decisions.md`](decisions.md) | The standing decisions up to 2026-12-30, one row each | no new rows; a new decision is its ADR, or `decisions/<slug>.md` when it is too small for one |
| `how-to/` | Procedures, numbers and the incidents behind a `CLAUDE.md` rule (emulator, soak, Room schema, batch, logging, build and test, releases, a Media3 bump, a Material3 bump) | `<subject>.md`; `CLAUDE.md` holds the rule and wins |
| [`features/`](features/_index.md) | One doc per feature — status, seam, files, tests | `<feature>.md` + `_index.md` |
| [`todos/`](todos/_index.md) | The live backlog — one file per item | `<slug>.md` |
| [`tests/`](tests/_index.md) | Testing strategy + coverage map | `_index.md`, and `<change>.md` for the tests of one change |
| [`drafts/`](drafts/subreddit-post.md) | Text drafted for Dewi to edit and post himself; never posted by Claude | `<subject>.md` |
| [`adr/`](adr/_index.md) | Architecture decision records — one per decision | `NNNN-title.md`; the number is from `python3 tools/docs/index.py next` |

## Frontmatter

Every doc starts with YAML frontmatter. Common fields:

```yaml
---
title: Search history
kind: feature | todo | index | reference | spec
status: shipped | in-progress | planned | dropped   # features & todos
priority: high | medium | low                        # todos
area: search | playback | channel | downloads | …
updated: 2026-07-25
in_short: When a search is kept, and where    # ADRs, todos and decisions: the question it answers, on one line
---
```

## Finding something, and adding it

`python3 tools/docs/index.py find why is dynamic colour off` looks in all of this folder and in `CLAUDE.md`. `adr`,
`decisions`, `todos` or `tests`, with or without words, prints one table.

Nobody adds a row to a shared table, because two pull requests that do clash in one line
([ADR 364](adr/0364-each-doc-carries-its-own-row.md)). Preflight says what is missing in a file. A file about tests is short:

```markdown
---
title: The docs index
kind: tests
updated: 2026-12-30
---

| What | Kind | Where |
|---|---|---|
| A row in a file's front matter is in the table | Python unit | `tools/docs/index_test.py` |
```

`features/` keeps its table.

## Maintenance (the one rule)

A change isn't done until its docs are updated in the same pass — see
[`CLAUDE.md`](../CLAUDE.md) for which ones. Bump `updated`. Keep it honest: `status: shipped`
means it's on `main` and verified.
