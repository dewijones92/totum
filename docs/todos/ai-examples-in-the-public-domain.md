---
title: The files that ask an AI use films in the public domain
kind: todo
status: open
priority: low
updated: 2026-12-26
---

# The files that ask an AI use films in the public domain

Example titles in this repo are made up or in the public domain (`CLAUDE.md`, hard stop 5). A few files are not there yet,
because a model has to know the titles in them, and a made-up title would test nothing:

- `tools/finder-eval/cases.json` and `tools/finder-eval/fake-claude`
- the examples in `cli/.../serve/Prompts.kt` and `cli/.../serve/tasks/SpoilerPrompts.kt`: these are sent to the model, so
  changing one changes what the app asks
- `tools/ai-dry-runs/morning_run.py`

**To do:** move them to films, shows and books in the public domain that a model does know. Lines 3, 4 and 5 of `cases.json` and
line 126 of `Prompts.kt` go first.

**How to know it did no harm:** the same dry runs before and after, with the real model, so the numbers stay comparable
(`tools/finder-eval/eval.py` for the finder, `tools/ai-dry-runs/` for the others). A prompt whose answers get worse keeps its
old example until a better one is found.

**Done when** `NAMES_REAL_DOWNLOADS` in `tools/ci/preflight.py` is empty and no file above names a title that is not in the
public domain.
