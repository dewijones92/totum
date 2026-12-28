package com.dewijones92.totum.ui.common

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.audiobook.ArchiveBooks
import com.dewijones92.totum.data.search.SearchHit
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.search.BookMenuSheet
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MarkUnplayedMenuTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val markPlayedLabel = context.getString(R.string.mark_played)
    private val markUnplayedLabel = context.getString(R.string.mark_unplayed)

    private val item = MediaItem(
        id = MediaItemId("ep-menu"),
        sourceId = SourceId("feed-menu"),
        title = "Sample Episode",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/ep-menu.mp3"),
    )

    private val marked = mutableListOf<Pair<MediaItemId, Boolean>>()

    private val actions = object : ItemActions {
        override fun queue(items: List<MediaItem>, next: Boolean) = Unit
        override fun addToPlaylist(items: List<MediaItem>) = Unit
        override fun peek(item: MediaItem) = Unit
        override fun download(item: MediaItem, audioOnly: Boolean) = Unit
        override fun deleteDownload(id: MediaItemId) = Unit
        override fun setPlayed(id: MediaItemId, played: Boolean) {
            marked += id to played
        }
        override fun sourceLink(item: MediaItem): (() -> Unit)? = null
        override val audioMode: Boolean = true
        override fun switchMode(item: MediaItem) = Unit
    }

    @Test
    fun inProgressItemSheetOffersMarkAsUnplayedAndMarkAsPlayed() {
        val states = mutableStateOf<Map<MediaItemId, PlayState>>(
            mapOf(item.id to PlayState.InProgress(300_000L, 1_800_000L)),
        )
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(
                    LocalItemActions provides actions,
                    LocalPlayStates provides states,
                ) {
                    ItemActionSheet(item = item, onDismiss = {}, pillar = MediaKind.PODCAST)
                }
            }
        }

        compose.onNodeWithText(markPlayedLabel).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(markUnplayedLabel).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(markUnplayedLabel).performClick()

        assertEquals(listOf(item.id to false), marked)
    }

    @Test
    fun playedItemSheetOffersMarkAsUnplayedOnly() {
        val states = mutableStateOf<Map<MediaItemId, PlayState>>(mapOf(item.id to PlayState.Played))
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(
                    LocalItemActions provides actions,
                    LocalPlayStates provides states,
                ) {
                    ItemActionSheet(item = item, onDismiss = {}, pillar = MediaKind.PODCAST)
                }
            }
        }

        compose.onNodeWithText(markPlayedLabel).assertDoesNotExist()
        compose.onNodeWithText(markUnplayedLabel).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun unplayedItemSheetHidesMarkAsUnplayed() {
        val states = mutableStateOf<Map<MediaItemId, PlayState>>(emptyMap())
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(
                    LocalItemActions provides actions,
                    LocalPlayStates provides states,
                ) {
                    ItemActionSheet(item = item, onDismiss = {}, pillar = MediaKind.PODCAST)
                }
            }
        }

        compose.onNodeWithText(markPlayedLabel).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(markUnplayedLabel).assertDoesNotExist()
    }

    @Test
    fun inProgressRowMenuOffersMarkAsUnplayed() {
        compose.setContent {
            TotumTheme {
                MediaItemRow(
                    item = item,
                    subtitleLines = emptyList(),
                    pillar = MediaKind.PODCAST,
                    onPlay = {},
                    playState = PlayState.InProgress(300_000L, 1_800_000L),
                    onSetPlayed = { played -> marked += item.id to played },
                )
            }
        }

        compose.onNodeWithContentDescription(context.getString(R.string.queue_menu)).performClick()
        compose.onNodeWithText(markUnplayedLabel).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(markUnplayedLabel).performClick()

        assertEquals(listOf(item.id to false), marked)
    }

    private fun show(states: Map<MediaItemId, PlayState>, content: @Composable () -> Unit) {
        val held = mutableStateOf(states)
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(
                    LocalItemActions provides actions,
                    LocalPlayStates provides held,
                    content = content,
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun aHalfWatchedItemsMenuShowsTheResetWithoutScrollingAndSaysWhereItGoes() {
        show(mapOf(item.id to PlayState.InProgress(300_000L, 1_800_000L))) {
            ItemActionSheet(item = item, onDismiss = {}, pillar = MediaKind.PODCAST)
        }

        compose.onNodeWithText("0:00", substring = true).assertIsDisplayed()
        compose.onNodeWithText(markUnplayedLabel).assertIsDisplayed()
        TestShots.take("half-watched-item-menu")
    }

    @Test
    fun severalChosenItemsGoBackToTheStartTogether() {
        val second = item.copy(id = MediaItemId("ep-menu-2"), title = "Second Episode")
        val both = listOf(item, second)
        show(mapOf(item.id to PlayState.InProgress(300_000L, 1_800_000L), second.id to PlayState.Played)) {
            SelectableMediaList("test", both, both, media = { it }) {
                LazyColumn {
                    items(both, key = { it.id.value }) {
                        MediaItemRow(item = it, subtitleLines = emptyList(), pillar = MediaKind.PODCAST, onPlay = {})
                    }
                }
            }
        }

        compose.onNodeWithText("Sample Episode").performTouchInput { longClick(percentOffset(HOLD_X, HOLD_Y)) }
        compose.onNodeWithText("Second Episode").performClick()
        TestShots.take("half-watched-items-chosen")
        compose.onNodeWithTag(SELECTION_ACTIONS_TAG).performScrollToNode(hasText(markUnplayedLabel))
        compose.onNodeWithText(markUnplayedLabel).performClick()
        compose.waitForIdle()

        assertEquals(listOf(item.id to false, second.id to false), marked)
    }

    @Test
    fun aBooksMenuPutsItsStartedChaptersBackToTheStart() {
        val chapter = MediaItemId("https://archive.org/download/a_book/1.mp3")
        val book = SearchHit.Book(
            title = "A Sample Book",
            subtitle = "A Writer",
            artworkUrl = null,
            feedUrl = ArchiveBooks.feedUrl("a_book"),
            identifier = "a_book",
            librivox = true,
        )
        val states = mapOf(
            chapter to PlayState.InProgress(300_000L, 1_800_000L),
            item.id to PlayState.InProgress(300_000L, 1_800_000L),
        )
        show(states) { BookMenuSheet(book, onDismiss = {}) }

        compose.onNodeWithText(markPlayedLabel).assertDoesNotExist()
        compose.onNodeWithText(markUnplayedLabel).performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals(listOf(chapter to false), marked)
    }

    private companion object {
        const val HOLD_X = 0.1f
        const val HOLD_Y = 0.5f
    }
}
