package com.dewijones92.totum.ui.common

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.theme.TotumTheme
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
}
