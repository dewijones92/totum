---
title: YouTube comments support sorting, pagination, rich badges, clickable timestamps and a per-video cache
kind: adr
status: accepted
updated: 2026-12-28
---

# 309. YouTube comments support sorting, pagination, rich badges, clickable timestamps and a per-video cache

- Status: Accepted (Dewi asked to improve comments in Totum on 27 Dec 2026; numbers 306–308 left open for parallel work)
- Date: 2026-12-27
- Extends: [ADR 56](0056-player-tabs-and-explore-mode.md) (player tabs), [ADR 291](0291-a-message-is-told-where-every-word-of-it-can-be-read.md) (Teller)

## Context

Totum's YouTube comments tab previously loaded only the first unpaged batch of top-level comments in YouTube's default
order, discarded the top-level continuation token and sort menu, omitted pinned/hearted/edited badges and avatars, hid
replies on comments whose reply count was formatted (such as `"1.2K"`), rendered timestamps as plain unclickable text,
had no retry on errors, and re-fetched from scratch whenever the user switched videos or returned to a video.

## Decision

1. **Extend `:lib:innertube` on the existing WEB `next` seam.** `YouTubeComments` adds `page(token)` alongside
   `forVideo(videoId)` and `repliesFor(token)`. `CommentsResponseParser` extracts `CommentSort` (`TOP`, `NEWEST`)
   tokens and total comment count from `commentsHeaderRenderer`, top-level continuation tokens separate from reply
   tokens, thread display order and `isPinned` from `commentThreadRenderer`, `isHearted` from
   `engagementToolbarStateEntityPayload` (with tooltip fallback), `isEdited` from `(edited)` suffixes, and raw
   formatted `replyCountText`.
2. **Keep comment state and caching in a focused `CommentsController`, `RepliesController` and `CommentsMemory`.**
   `WatchViewModel` delegates all comment and reply state to them. They deduplicate appended pages by comment ID, retry
   failed pages without dropping loaded content, and retain up to 20 videos' pages, chosen sort order, and expanded
   replies in an in-memory LRU cache.
   - **One request at a time for the list, and one for each thread.** Another video or another sort cancels the request
     before it, so its answer cannot show in the wrong place and a call still queued at the polite gate never goes out.
     Closing a thread does not cancel: the answer is kept, and opening the thread again asks nothing more.
   - **A chosen sort counts only once it has loaded.** A video whose Newest failed comes back with its Top comments.
   - **"Turned off" is never cached.** YouTube says it by leaving the comment section out, which a refused or changed
     answer does too, so coming back to the video asks again.
   - Every answer is logged under `[watch]`: how many came, whether another page follows, the sorts offered, or why it
     failed.
3. **Reuse existing app seams in the UI.** Comment text reuses `String.withLinks` (`LinkSpan.kt` / `Timestamps.kt`) and
   seeks via `SeekAsk(SeekSource.COMMENT_TIME_LINK, ...)`. Avatars reuse `MediaThumbnail`. Copying reuses
   `rememberCopier()` through `Teller` (never `Toast`). Long comments collapse at 5 lines with `TextOverflow.Clip`
   behind an explicit **Show more / Show less** toggle declared in `tools/ci/preflight.py`.

## Consequences

- Switching between Top and Newest, loading more comments or replies, and returning to a previously viewed video all
  work without duplicate rows.
- Replies on high-traffic comments with formatted counts (`"1.2K"`) are now reachable instead of hidden.
- Tapping a timestamp in a comment jumps playback to that moment and records `[seek]` diagnostics under
  `SeekSource.COMMENT_TIME_LINK`.
- Comment cache lives in memory for the current session only (not persisted to Room).
