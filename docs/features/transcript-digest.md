---
title: TL;DR, chapters and ask about this video
kind: feature
status: built 2026-11-07, Batch A (JVM tests written 2026-11-07; not yet seen on a device)
area: ai/player
updated: 2026-12-25
---

# ✨ TL;DR, chapters and ask about this video

In the player's Transcript tab: a three-line summary with tap-to-jump chapters, and a box that answers "what did they
say about X?" from the transcript with moments to jump to. Decisions, the dry runs and the limits:
[ADR 142](../adr/0142-tl-dr-chapters-and-ask-about-this-video-are-one-transcript-digest.md); the briefs, tests
and what is still owed: [tl;dr and chapters](../todos/tldr-and-chapters.md), [ask about this video](../todos/ask-about-this-video.md).

## What it does

1. Open a video or podcast that has a transcript, then the **Transcript** tab. Items of ten minutes or more offer
   **✨ Summarise this**; the progress strip shows it working (a few seconds to half a minute).
2. The card shows three lines, a chapter list (tap one to jump; the one playing is bold) and a note that AI wrote it.
   It is kept on the phone, so it is there next time without a call; **🔄 Summarise again** makes a new one.
3. **✨ Ask about this** takes a question. The answer is one to three sentences, then up to three
   "▶️ 12:05 · “quote”" lines; tapping one seeks there. When the transcript was too long to send whole, "✂️ … parts of it were not
   read" stands under the answer. When the transcript does not cover it the answer says so and offers
   nothing to jump to; an answer whose moments could not be confirmed in the transcript says that too.

## Seam

- `core/data/digest/`: `TranscriptText` (cues to timed blocks, the text sent, thinning, picking the blocks that fit a
  question), `DigestRules` (the checks applied after the call), `MomentPlace` (where a quote was said), `DigestService` (the phone's client, the on-disk cache
  `digests.json`), the request and answer types.
- Pi: `cli/.../serve/tasks/TranscriptPrompts.kt`; routes `POST /ai/transcript-digest` and `/ai/transcript-ask`, caller
  `transcript`, no tools. `TranscriptRequestTool` is the dry-run helper that builds a request from a caption file.
- App: `ui/player/TranscriptDigestPanel.kt`, shown by `TranscriptSection`; `LocalDigests` is provided with the other row
  capabilities.
- Reused: `HttpAiJobs` and the AI job routes ([ADR 141](../adr/0141-a-spoiler-shield-hides-results-in-titles-pictures-and-lengths.md)),
  `TranscriptLoader` and its cues, the transcript tab's seek callback, the operations strip.

## Ready overnight (11 Dec 2026, [ADR 235](../adr/0235-the-pi-and-phone-say-when-they-drift-and-share-resume-pre-summaries-and-an-inbox.md); off by default)

Settings → Morning → **🌙 Summaries ready overnight**. The phone gives the Pi up to 30 candidates (queue and Long ones, 10
minutes or more); between 02:00 and 06:00 the Pi summarises at most three a night with the same prompt (caller
`presummary`, Haiku, no tools) and the phone takes the results into its digest cache about every three hours, so the Transcript
tab shows the TL;DR with no wait. An item that gave no transcript (there was none, or it could not be fetched) goes behind the others the next night (since 25 Dec 2026), so it
cannot use up the six looks a night. Code: `OvernightDigests` (Pi), `PreSummarySync`, `DigestService.adoptFromHome` (`:core:data`).
**The prompt has not been dry-run on the model**: `tools/ai-dry-runs/presummary_run.py` is the rig and the runs are owed. The
summary appears when the Transcript tab loads (it does not push into rows).

**Is it about this transcript?** (since 25 Dec 2026) A kept summary, from home or made here, whose block count is more than about 5 %
(at least 2 blocks) away from the loaded transcript's is shown with "⚠️ Made from another version of the transcript, so the times may be
off". It is not hidden and not made again by itself. One kept without a count is not compared. Log: `summary shown [AGREES |
ANOTHER_VERSION | NOT_COMPARED: made from N block(s), this transcript has M …]`. Tests: `DigestFitTest`,
`SummaryFromAnotherTranscriptTest`.

## Limits, honestly

A transcript over about 100,000 characters (roughly 2 hours of speech) is thinned for a summary and chosen by keyword
for a question, to keep the call inside the model's context (the prompt itself goes to `claude -p` on stdin, so the
operating system's argument limit no longer applies; a prompt over 700 KB is refused with "❌ The text is too long to
send"). For an item the spoiler shield is hiding, the tab says "🙈 Hidden until watched" instead. A question
in other words than the programme used can miss a part that was cut or left out. A question's moment is the start of its block, so it can
sit up to 20 seconds before the sentence. Only YouTube captions were dry-run.

## Diagnostics

`digest` lines: what was summarised, the cues, blocks and characters sent, a kept summary reused (no call), a question and
whether the parts were chosen for it, every chapter or moment tapped. On the Pi: what the model gave, what the
checks kept, and for each moment the second given, the second kept and the rule that decided.

## A page that is left (2026-12-25, [ADR 280](../adr/0280-a-look-that-failed-is-not-a-look-that-found-nothing-and-work-that-was-done-is-not-forgotten.md))

"Summarise again" and a question run in the app's scope (`DigestRuns`, given to the page by `LocalDigests`), so they finish when the page is
left and the answer is there on coming back. Kept until the app closes: 20 questions each for the last 20 items. A failure stands beside
the old summary; Cancel says "✋ Stopped". Tests: `DigestRunsTest`, `SummariseAgainSaysHowItWentTest`.

## A long programme (2026-12-25, [ADR 142](../adr/0142-tl-dr-chapters-and-ask-about-this-video-are-one-transcript-digest.md) amended)

The parts chosen for a question reach the model whole, however long the programme is, and a moment lands where its quote was said, also after the
first hour. Tests: `TranscriptTextTest`, `MomentPlaceTest`, `MomentsOfTheDryRunsTest`, `AiRequestTextsTest`, `DigestServiceTest`,
`AnAnswerFromPartsOfATranscriptSaysSoTest`. Not seen on a phone.
