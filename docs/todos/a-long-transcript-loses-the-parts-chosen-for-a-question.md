---
title: ✂️ A question about a long transcript can lose the parts chosen for it
kind: todo
status: done 2026-12-25
priority: medium
area: ai
updated: 2026-12-25
---

# ✂️ A question about a long transcript can lose the parts chosen for it

**Done 2026-12-25**, not as in the first fix below. The dry runs and what was decided are in
[ADR 142](../adr/0142-tl-dr-chapters-and-ask-about-this-video-are-one-transcript-digest.md).

**Left open:** the lines not chosen are cut at 100 characters even when there is room for more, so just over the limit about a third of the text is
sent; filling the room was tried on two inputs and the answers were no better.

Found by reading on 24 December 2026; no report about it.

**What happens.** For a question about a long transcript, `TranscriptText.forQuestion`
(`core/data/src/main/kotlin/com/dewijones92/totum/data/digest/TranscriptDigest.kt`) sends the parts that fit the question whole and a
glimpse of every other block. The time stamp in front of each block is not counted, so for a long programme the text is over the
limit. The Pi then shortens every line evenly, the chosen parts included.

**The fix is written.** Commit `5ebaa96ae` counts the stamps, and sends only the chosen parts when not even the stamps of the others fit.
It has two tests. It was taken out of the pull request for
[ADR 280](../adr/0280-a-look-that-failed-is-not-a-look-that-found-nothing-and-work-that-was-done-is-not-forgotten.md) because it changes what an
AI is given, and that needs dry runs with the real model first.

**The dry runs it needs** (the model, system prompt and options the Pi uses; every answer read; recorded in
[ADR 142](../adr/0142-tl-dr-chapters-and-ask-about-this-video-are-one-transcript-digest.md)):

- The exact request texts from the real code, old and new, written out by a CI job.
- About six invented transcripts of different lengths: a short one, one just over the limit, one of 4 hours or more.
- Questions whose answer is early, in the middle and late, and one the transcript does not answer.
- Check that the answer is right, that each moment points at the right time, and that nothing is made up where only the chosen
  parts were sent.

The [digest todo](the-morning-digest-drops-titles.md) needs the same way of working, so do them together.
