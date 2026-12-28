---
title: YouTube comments — sorting, pagination, rich badges, timestamps and per-video cache
kind: feature
status: built 2026-12-27 (ADR 309; tests written)
area: player
updated: 2026-12-28
---

# YouTube comments

Comments live in the Comments tab of the full player (`PlayerTabs` → `CommentsSection`) and are fetched over
unauthenticated InnerTube WEB `next` calls through `:lib:innertube` (`YouTubeComments` / `HttpYouTubeComments`).

## What it does

- **Sort order (Top vs Newest):** `CommentsResponseParser` extracts the sort menu tokens (`CommentSort.TOP`,
  `CommentSort.NEWEST`) and total comment count from `commentsHeaderRenderer`. `PlayerComments` shows wrapping
  `FilterChip`s (`🔥 Top`, `🕒 Newest`) when multiple sorts are available and keeps them steady while switching.
- **Pagination for comments and replies:** Top-level continuation tokens and reply continuation tokens load cleanly via
  `YouTubeComments.page(token)` and `YouTubeComments.repliesFor(token)`. Loaded pages deduplicate by comment ID and
  keep existing items intact with an inline **Try again** action when a page fails.
- **Threaded replies:** Every comment with a `replyToken` shows a clear reply count pill (including formatted counts
  such as `"1.2K"`), expands inline with a vertical thread accent line, supports loading spinners, retry on failure,
  and multi-page reply pagination.
- **Clickable timestamps and links:** Comment text reuses `String.withLinks` (`LinkSpan.kt` / `Timestamps.kt`), the
  same seam used by `DescriptionSection`. Tapping a timestamp like `1:23` or `1:02:03` seeks playback through
  `SeekAsk(SeekSource.COMMENT_TIME_LINK, ms, ...)` and logs under `[seek]`.
- **Rich metadata and readability:** Shows circular commenter avatars (`MediaThumbnail`), **📌 Pinned** banner,
  **Creator** pill, verified icon, **❤️ Creator** hearted badge (parsed from `engagementToolbarStateEntityPayload`
  with tooltip fallback), like count, **Edited** marker (stripping YouTube's trailing `(edited)` suffix from
  `publishedTime`), subtle **Copy** action via `rememberCopier()` / `Teller`, and collapsible **Show more / Show less**
  for long comments (`COMMENT_COLLAPSED_LINES = 5`, `TextOverflow.Clip`, declared in `tools/ci/preflight.py`).
- **Per-video in-memory cache:** `CommentsMemory` (bounded LRU of 20 videos), shared by `CommentsController` and
  `RepliesController`, keeps loaded pages per sort, chosen sort order, and expanded replies so reopening comments or
  returning to a video restores state immediately without re-fetching. "Turned off" is not kept, so it is asked again.
- **Nothing late or doubled:** another video or sort cancels the request before it; a thread closed while it loads stays
  closed, and opening it again waits for the same request.
- **While something plays on a Pi target** the tab says that comments load on this phone only. While the phone casts to a
  TV, a tapped time seeks the TV, by the same `seekTo` as the seek bar.
- **In a report:** the `[watch]` lines say what every request brought or why it failed.

## Seams reused

- `YouTubeComments` / `InnerTubeClient` (`:lib:innertube`)
- `String.withLinks` / `Timestamps` (`app/…/ui/common/LinkSpan.kt`)
- `SeekAsk` / `SeekSource.COMMENT_TIME_LINK` (`app/…/ui/player/SeekAsk.kt`)
- `MediaThumbnail` (`app/…/ui/common/MediaThumbnail.kt`)
- `rememberCopier()` / `Teller` (`app/…/ui/common/LinksAndCopy.kt`)

## Coverage

| Level | What it holds |
|---|---|
| JVM unit (`:lib:innertube`) | `CommentsResponseParserTest`, `HttpYouTubeCommentsTest` — pinned, creator, verified, hearted, edited, formatted reply counts, Top/Newest sort tokens + positional fallback, total count text, top-level vs reply continuations, `page(token)`, `repliesFor(token)`, disabled vs empty vs failures |
| JVM unit (`:app`) | `WatchCommentsTest` — pagination deduplication & retry, Top/Newest switching & caching, sort error retry, reply expand/collapse/cache/pagination/retry, per-video LRU cache restoration across video switches, slow answers given up on a video or sort switch, threads closed and reopened while loading, timestamp link parsing & `SeekSource.COMMENT_TIME_LINK` logging |
| Instrumented (`:app`) | `PlayerCommentsUpgradeTest` — rich badges, long comment expand/collapse, largest font size (`2x`), reply expansion, sort switching, timestamp tap seeking, distinct error/disabled/empty states, screenshots `comments-rich-list`, `comments-rich-list-largest-letters`, `comments-replies-expanded` |
