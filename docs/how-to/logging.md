---
title: Logging and diagnostics: log generously, provable in the wild
kind: reference
updated: 2026-12-30
---

# Logging and diagnostics

The rule itself is in `CLAUDE.md` ("Log every decision a user would notice"), which every session loads and which wins if the two ever disagree; change the rule there and here in the same commit. This file is the full account: the procedure, the numbers and the incidents that earned it, moved from `CLAUDE.md` at commit `698933d9` on 2026-11-28.

- **Log generously — err on the side of far more.** Dewi's standing instruction
  (2026-07-28): *"would we benefit from FAR MORE THINGS being logged??? in this repo,
  always err on the side of MORE LOGS/DIAGS."* This app is debugged almost entirely
  from diagnostics reports sent off a phone that is not in front of you, so an
  unlogged decision is an unanswerable question. It has cost real time twice: a
  23-second stall was invisible because nothing recorded stalls, and "the position
  clears when I switch tabs" could not be investigated at all because tab switches
  were not recorded. When adding any branch that decides something a user would
  notice — advance or don't, skip or don't, retry or give up, use this stream or that
  one — **log the decision and the reason for it**, not just the outcome. Prefer a
  line that says why nothing happened; silence is the hardest thing to debug.
  The one real constraint is the report buffer: it holds a bounded number of events,
  so anything firing many times a second must be counted and logged periodically
  (see `SILENCE_LOG_EVERY`) rather than dropped. Counted, never silent.
- **Every change must be provable in the wild from its logs and diagnostics alone —
  this is a MUST, not a preference.** Dewi, 2026-08-06: *"we need to collect
  logs+diags verbosely to make sure what we do works in the wild … this is a MUST!!!
  and be able to be read very well after the fact"*. A feature is not done when it
  passes tests; it is done when a report sent from his phone a week later can settle
  **whether it actually worked there**. So when you ship anything, ask: *if this
  silently misbehaves on his device, which line in the next report tells me?* If the
  answer is "none", the instrumentation is part of the change, not a follow-up.
  Three rules follow, each earned:
  - **Log the inputs, not only the outcome.** A decision line that omits what it
    decided from cannot be re-judged after the fact. "skipped it" was identical whether
    a downloaded file existed or not — which is exactly how the offline-video bug
    survived (2026-08-06). Now the line carries the copy, the network and the mode:
    `route <id> -> … [handle=Video copy=audio-only offline=true listen=false]`.
  - **A report must be able to answer the obvious next question.** Report 0.1.346
    carried the whole 97-item queue and every setting, and not one word about what was
    on the disk — so "was it downloaded?" was unanswerable and the diagnosis had to come
    from reading code instead. State blocks are cheap; add the counters AND the per-item
    detail (`downloads.queueStates`), because a total cannot say whether the item that
    was *tapped* was there.
  - **Write it to be read months later by someone with no context**: name the field
    (`playing=`, `copy=`), spell the units, prefer a whole phrase over a flag, and never
    let two different situations produce the same line.
  - **A count is named for what it counts** (11 Dec 2026). A target's diagnostics said `queued=3` and the "answered"
    line said `queued=1`: the first was every entry the device holds, the second how many of the items just sent it
    holds, so the same word gave two numbers for one device. They are now `entries=` (everything it holds),
    `stillToCome=` (`TargetState.stillToCome()`: what is after the current item and playable) and `askedHeld=` (of the items
    just sent, how many it holds). Pick the word for the set, never the generic "queued".
  - **A new feature proves itself on its first use on a real phone** (11 Dec 2026, ADR 234). Add one entry to
    `FirstUses.Feature` (`:lib:common`) and one `FirstUses.note(feature, inputs, outcome)` at the point the feature has
    done its thing: the first call on a phone logs a `first-use` line and the next report's `firstUses` state key carries
    it (`firstUses.notSeenYet` lists what has not run yet). Give it the inputs the decision was made from and the outcome,
    in words. It records nothing under instrumentation or on an emulator and the report says why; the proved set is kept in
    `files/first-uses.tsv`, so it means "first use on this install".
- **A line that repeats a fact is logged when the fact changes** (11 Dec 2026, [ADR 238](../adr/0238-the-kept-log-ring-gives-each-tag-a-share-repeats-are-logged-on-change-and-background-work-has-its-own-tokens.md)).
  The kept ring holds 1,000 lines of 27 tags (`Breadcrumbs.KEPT_TAGS`, counted 22 Dec 2026 when `exits` joined; 25 when
  this was written) for 12 hours, and in the field one repeating line (the player's "up next: N of M
  will be skipped", cast discovery's merges, a platform fact logged every 100 parses) was 13-52% of it, so the "12-hour" ring
  spanned 44 minutes to 9 hours. Where the same decision is judged again and again, say it with
  `LogOnChange(tag).log(key, line)` (`:lib:common`; it logs only when `line` differs from the last one said under that `key`,
  and repeats an unchanged line with a count every 30 minutes), put the
  inputs in the line so a change of any of them changes it, and keep the running count somewhere a report reads
  (`SafeXml.diagnostics()` in the state block; `Vitals`). Do not drop the line: "the counts were 3 of 40 from 10:02 to 10:41" is
  the answer a report needs. A line that is chatty by nature is still counted and logged periodically (`SILENCE_LOG_EVERY`).
- **What an AI got wrong is logged as a length.** Its error can quote what it was asked: a transcript, a title. The words
  are for the screen; a log line takes `AskOutcome.Failed.forTheLog`, and the end of a job is made with
  `OperationEnd.Failed(outcome)`, never from the words (30 Dec 2026). Totum's own fixed sentences are logged in full, so
  that a missing token and a busy server stay apart. Whose words they are is said where the `Failed` is made
  (`WhoseWords`); when nobody says it, they count as quoted. An HTTP body always does.
- **A seek says which control asked** (17 Dec 2026). A seek to a place from the player screen goes through
  `SeekAsk(source, toMs, detail)` and `rememberSeekAsks` (`ui/player/SeekAsk.kt`) (the relative skip buttons do not; ADR
  249 says why), which logs it once under `[seek]` with the source in words, the
  place it left and the place asked. A new control that seeks adds a `SeekSource` (with its `words`, never an enum or class
  name, which R8 renames) and puts its own facts in `detail`; it does not log its own line. The sources are listed in
  `docs/features/crash-reporting.md` ("Which control asked, and how").
- **The kept ring gives each tag a share.** A tag over its share (capacity divided by the tags in the ring) loses its own
  oldest lines first, so no tag can push the others out, and the snapshot starts with one `log-ring` line saying how many lines
  were dropped and from which tag. If a report starts with that line, read who it names before trusting how far back the trail
  goes.
- Debug logging must be prefixed `dewidebug`. **Keep it committed** until Dewi says
  otherwise (his standing rule, which reverses the earlier strip-before-commit one):
  these lines are often useful again. Make a chatty one reasonable — log only the
  interesting case, or lower its frequency — rather than deleting it.
