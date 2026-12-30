---
title: Totum — agent entry point
kind: index
updated: 2026-12-23
---

# AGENTS.md

**This repo holds two apps.** Totum (this file, the root) and **Aerarium**, the finance hub under
[`aerarium/`](aerarium/AGENTS.md), which has its own entry point, `CLAUDE.md` and `docs/`. If your work is in
`aerarium/`, start at [`aerarium/AGENTS.md`](aerarium/AGENTS.md). The root `CLAUDE.md`'s general rules bind both.

**First read [how we work](https://github.com/dewijones92/semel-scriptum-ubique-valet/blob/main/working-rules.md)**, the rules
all of Dewi's repositories share: building, testing, pull requests, reviews and batches. To print it:
`gh api -H 'Accept: application/vnd.github.raw' repos/dewijones92/semel-scriptum-ubique-valet/contents/working-rules.md`.

1. **[`CLAUDE.md`](CLAUDE.md)**: what is different or easy to get wrong here. Read all of it next. Its "Read before you…"
   table says which doc below is required for which job.
2. **[`docs/`](docs/README.md)**: living documentation with YAML frontmatter.
   - [`docs/spec.md`](docs/spec.md): what Totum IS and which behaviours must never break.
   - [`docs/architecture.md`](docs/architecture.md): the unified seams and the module map.
   - `python3 tools/docs/index.py find <words>`: every standing decision, todo and test (the old rows are in
     [`docs/decisions.md`](docs/decisions.md)).
     The ADRs in [`docs/adr/`](docs/adr/_index.md) are the authority.
   - `docs/how-to/`: procedures and the incidents behind them.
   - [`docs/features/`](docs/features/_index.md): one doc per feature (status, seam, files, tests).
   - [`docs/todos/`](docs/todos/_index.md): the live backlog, one file per item.
   - [`docs/tests/`](docs/tests/_index.md): testing strategy and coverage map.
   - [`docs/features/command-line.md`](docs/features/command-line.md): the desktop front end, which shares the app's
     extraction stack and must not grow a second copy of it.

How a change lands is in [`docs/how-to/release-and-performance.md`](docs/how-to/release-and-performance.md), and why in
[ADR 248](docs/adr/0248-changes-reach-main-by-pull-request-with-required-checks-that-always-report-and-claude-merges-its-own-green-prs.md).
