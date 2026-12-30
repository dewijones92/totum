---
title: Aerarium docs
kind: index
updated: 2026-10-31
---

# Aerarium documentation

| Dir                               | What                                      | Convention                    |
| --------------------------------- | ----------------------------------------- | ----------------------------- |
| [`adr/`](adr/_index.md)           | Architecture decision records             | `NNNN-title.md`               |
| [`features/`](features/_index.md) | One doc per feature: status, files, tests | `<feature>.md` + `_index.md`  |
| [`todos/`](todos/_index.md)       | The live backlog                          | `<slug>.md`                   |
| [`tests/`](tests/_index.md)       | Testing strategy and coverage map         | `<change>.md`                 |

Every doc starts with YAML frontmatter carrying `updated: YYYY-MM-DD`; bump it when you touch the doc.
`pnpm preflight` checks the frontmatter and that every feature and e2e spec is described. ADRs, todos and tests
have no shared table to add a row to: see [Totum's docs](../../docs/README.md), "Finding something, and adding it".
