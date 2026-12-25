---
title: ✂️ A question about a long transcript can lose the parts chosen for it
kind: todo
status: open
priority: medium
area: ai
updated: 2026-12-25
---

# ✂️ A question about a long transcript can lose the parts chosen for it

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
