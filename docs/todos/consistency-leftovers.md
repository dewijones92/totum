---
title: Consistency leftovers (ADR 108)
kind: todo
status: swept 2026-11-13; six rows closed 2026-12-24; open are D3, audits 11 and 34, search marks, the latest-upload views and the day-only sentinel
area: ui
priority: medium
updated: 2026-12-24
---

# Consistency leftovers

What [ADR 108](../adr/0108-consistent-everywhere-and-its-recorded-exceptions.md) still owed after the 2026-10-31
audit (`C:\Users\DewiJones\claude-html\totum-consistency-audit-2026-10-31.html`: 49 inconsistencies, D1 to D8),
re-checked against the code on 2026-11-13 (`main` at `beaaafc8`), not against the ADR's word. The recorded
exceptions in the ADR are decisions, not leftovers, and are not listed.

Effort: S under an hour, M a few hours, L a day or a schema change.

| Item | State | Evidence | Effort |
|---|---|---|---|
| Channel page rows carry the account's watched marks (triage finding 95) | ✅ done 2026-11-13 | `ChannelViewModel.readAccountProgress` asks `ChannelAccountProgress` when the Videos tab loads, the same read a group makes (`ChannelSourceItems.accountProgressOf`); `ChannelAccountProgressTest` (4 tests); [ADR 96](../adr/0096-a-group-asks-the-account-how-far-each-video-was-watched.md) amended | done |
| Clear all recent searches offers Undo | ✅ done 2026-11-13 | `SearchViewModel.clearHistory` returns the slots, `restoreHistory(List)` puts them back, `rememberClearRecent` in `ui/common/RecentSearches.kt`; three tests in `SearchViewModelTest` | done |
| The stale comment saying stored rows drop duration, views and date (audit 49) | ✅ done 2026-11-13 | `CachedFeedEntities.kt:19-22` now says what `PlaylistItemColumns` really carries; `PlaylistItemColumns.kt:50-80` has the columns | done |
| D3: fold the thin top busy bar into the progress strip | 🔓 open | `busy/BusyBar.kt:51` still draws its text-less bar, mounted at `ui/TopLayers.kt:15`; needs a design for background lookups, which the bar covers today and which must not fill the strip | M |
| Audit 11: stored queue, history and download rows lose show notes and chapters | 🔓 open, left alone (touches downloads) | `PlaylistItemColumns.kt` `playlistItemFrom` (about line 90) builds a `MediaItem` with no `description` (`MediaItem.kt:48`) or `chapters` (`MediaItem.kt:69`); `TotumDatabase.kt:27` is `version = 28`, so it is a v29 bump with `RollBack.kt` and the whole `:core:database` instrumented suite, and `RoomDownloadStore` implements the same columns | L |
| Audit 32: private page spinners instead of the progress strip | 🟡 the clear ones done 2026-12-24, the rest listed below with why | On the strip now, with Cancel: the All subscriptions channel check (`AllSubscriptionsViewModel.showingTheCheck`, "N of M channels"), following a show from its page (`PodcastsViewModel.subscribe(shownAs)`) and importing subscriptions (`ImportExportViewModel.import`, "N of M"). The shared loading look instead of a private spinner: the music pages and All subscriptions (`ListLoading`), Search's next page (`LoadingMoreFooter`). Tests: `AllSubscriptionsViewModelTest`, `PodcastsViewModelTest`, `ImportExportViewModelTest`, `AllSubscriptionsListTest`, `ImportResultTest` | see below |
| Audit 34: empty states come in six looks | 🔓 open | `EmptyState` (8 screens), `ListMessage` (`ui/common/ListStates.kt:17`, 7 screens), `sectionEmpty` (`DownloadsSections.kt:108-119`), `Hint` (`MusicScreen.kt:96`, `DiagnosticsScreen.kt:66`), `PlayerNote` (`RelatedVideos.kt:40`, `PlayerComments.kt:51`), `LyricsNote` (`PlayerLyrics.kt:67`), bare `Text` (`JellyfinScreen.kt:137`, `GroupScreen.kt:137`, `PlayerTabs.kt:118`, `GroupPicker.kt:68`). Compose-only, no JVM seam, so a fix needs screenshots and an instrumented check | M |
| Audit 43: three search-field designs, and the group "add a channel" search has no recent searches | ✅ done 2026-12-24 | `ui/common/SearchBox.kt` is the one search field, with its recent searches: Search, every filter, a channel's search, the transcript, a group's "add a channel", 📱 On this phone and the work-apps picker. ✨ Ask's input is a message box, not a search field, and `AddToPlaylist`'s field names a new playlist ([ADR 83](../adr/0083-every-search-box-offers-its-recent-searches.md)); `SearchFieldArchitectureTest`, `GroupEditSheetTest`, `ChannelSearchBoxTest`, `TranscriptSearchBoxTest`, `WorkAppsPickerSearchTest` | done |
| Group membership Undo re-adds the channel at the end, not in its old slot | ✅ done 2026-12-24 | `SourceGroupStore.removeMember` answers with the `MemberSlot` it left and `restoreMember` puts it back there (the `position` column that was already stored, so no schema change); `RoomSourceGroupStoreTest` (three new), `UndoPutsAMemberBackInItsSlotTest` | done |
| Follow-up of finding 95: Shorts tab, later pages and handle-only channels still lack the account's marks | 🟡 built 2026-12-24, to be confirmed from a phone report | `ChannelAccountProgress.readPage` asks the Shorts tab, follows the account's continuation once for each later page, and reads a handle-only channel under its resolved id, on its page and in a group; whether YouTube's TV Shorts tiles carry a length to go with the percentage is unproven ([ADR 96](../adr/0096-a-group-asks-the-account-how-far-each-video-was-watched.md)) | check the `account-progress` lines |
| Handle-only channels (a `/@handle` URL with no `UC…` id) have no Live tab and no Shorts tab | ✅ done 2026-12-24 | `ChannelViewModel.idOnceLookedUp` waits for the id yt-dlp resolves, and Videos (with dates), Live, Shorts, Playlists and the channel's search all use it; one lookup each time the page is opened, another only on "Try again"; nine tests in `ChannelTabsReloadTest` ([ADR 178](../adr/0178-a-channels-past-streams-are-its-live-tab-found-through-its-tab-list.md)) | done |
| Search results and related videos show only the marks the history and feeds happened to carry | 🔓 open, needs a decision | their rows come from the web InnerTube, which carries no resume overlay (`HttpYouTubeFeeds.kt:43` and `HttpYouTubePlaylists.kt:45` are the only parsers that feed `SeenProgress`); there is no per-video progress call to ask, so this is a product call, not a bug fix | M |
| The All subscriptions latest-upload line has no views (a Room table of title, author, picture, date) | open 2026-11-27, recorded in [ADR 192](../adr/0192-one-watch-page-parse-fills-views-everywhere.md) | `ChannelLatestEntities.kt` `RoomChannelLatestStore`; the line shows no facts block, so only a column would be added | L (schema bump) |
| Starred, playlist and History rows saved with no views stay without until played or queued | ✅ done 2026-12-24 | `SharedMetadataRepair.repairSaved` asks about twenty of them, at most once a day and never on mobile data, through the queue's own lookup, and whatever any repair learns fills every saved copy (`learnFacts` on both stores, no schema change); `SavedRowsLearnTheirViewsTest`, `RoomUndoTest` (two new) ([ADR 192](../adr/0192-one-watch-page-parse-fills-views-everywhere.md)) | done |
| A day-only date is the noon-UTC sentinel, not a field | open 2026-11-27 | `PublishedAge.isDayOnly`; an explicit "date only" flag on `MediaItem` would be a schema bump across five tables | L |

## Spinners that stay where they are (audit 32, 2026-12-24)

- **`AddByAddressDialog`** (a podcast or a channel): the strip is behind the dialog, so the dialog has to say it itself.
- **A search result's own spinner** (`SearchScreen`, `YoursSection`): it says which row is being opened.
- **Search's bars** (`Results.Searching`, `SectionSearching`): they stand where the results will be and say which section
  is still coming; a strip line for every search would jump the page down and up again.
- **`AskScreen`**: the ask is already on the strip; the bar in the conversation says which answer is being written.
- **`AccountScreen` (starting)**: the page has nothing else to show until the code arrives. **`StatsScreen`**: a read of
  this phone's own log, not a task.
- **`ChannelScreen.RefreshingBar`**: a quiet refresh of a list you can already use. Whether background refreshes belong on
  the strip is D3's question above, so it waits for that.

The import screen's "Working" row, found on the way, moved the same day: an import is on the strip with its count, and
Cancel leaves "Stopped part-way" with what was already added (`ImportExportViewModel.import`, `ImportExportViewModelTest`).

## What was checked and is still fixed

Re-read in the code on 2026-11-13, so the ADR's "fixed" holds: search results carry SHORT and LIVE
(`InnerTubeVideoSearchSource.kt:34-36`), a video opened by link keeps its live kind (`ContentKinds.kt:7`, used by the
resolver), the channel fallback keeps views and members-only (`DefaultChannelRepository.kt:42-43`), one failed publish-day
lookup is asked again (`PublishDays.kt:45`), podcast-search rows have the follow mark (`SearchScreen.kt:412`), Playlist,
Podcast feed and Playlists use the skeleton (`ListLoading` in all three), the clock parser is one copy
(`lib/common/.../ClockText.kt`), an episode with no guid is keyed by title and date (`DefaultPodcastRepository.kt:224-226`),
and the wording vocabulary (error, retry, subscribe, members-only, live) reads one way in `strings.xml`.
Audit items 1 to 10, 12 to 31, 33, 35 to 42, 44 to 48 were fixed in batches 1 to 4 (ADR 108); the ones above are the
ones I opened the code for.

## Not touched on purpose

The device picker, targets, casting and downloads are other builders' ground (2026-11-13): audit 11 above reaches the
downloads store, and the Pi target's remote queue is recorded in ADR 108 as not covered.
