package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.CarryOnItem
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.targets.DeviceMark
import com.dewijones92.totum.targets.DeviceMarkState
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.LocalDeviceMarks
import com.dewijones92.totum.ui.common.MiniPlayerBar
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.common.words
import com.dewijones92.totum.ui.library.LibraryCarryOn
import com.dewijones92.totum.ui.library.carryOnSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DeviceMarkLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    private val container = FakeAppContainer()
    private val pausedOnBar = DeviceMark(
        "bar",
        "🔊 Living room soundbar",
        0xFF7B3FE4L,
        DeviceMarkState.PAUSED,
        positionMs = 3_753_000,
    )

    private fun shown(marks: Map<String, DeviceMark>, content: @Composable () -> Unit) {
        val marksState = mutableStateOf(marks)
        compose.setContent {
            TotumTheme {
                ProvidePlayStates(container, onOpenSource = {}) {
                    CompositionLocalProvider(LocalDeviceMarks provides marksState) {
                        Box(Modifier.width(NARROW_WIDTH)) { content() }
                    }
                }
            }
        }
    }

    private fun playing() = PlaybackState(
        itemId = MediaItemId(MINI_ID),
        title = "Tennis rally",
        artist = null,
        artworkUrl = null,
        isPlaying = false,
        positionMs = 3_753_000,
        durationMs = 4_000_000,
        speed = 1f,
        hasVideo = true,
    )

    @Test
    fun aLongDeviceMarkBesideTheMiniPlayersTitleLeavesTheTitleItsWidth() {
        shown(mapOf(MINI_ID to pausedOnBar)) { MiniPlayerBar(playing(), onTogglePlayPause = {}, onExpand = {}) }

        val node = compose.onNodeWithText("Tennis rally", useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val lines = layouts.single().lineCount
        val size = node.size
        assertEquals("title wrapped onto $lines lines (${size.width} x ${size.height} px)", 1, lines)
        assertTrue("title is ${size.width} px wide and ${size.height} px tall", size.width > size.height)
        compose.onNodeWithText(pausedOnBar.words(), useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("device-mark-mini-player")
    }

    @Test
    fun aCarryOnCardWearsTheSameDeviceMarkAsARow() {
        val item = MediaItem(
            id = MediaItemId(CARRY_ID),
            sourceId = SourceId("s"),
            title = "A film paused on the soundbar",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=$CARRY_ID"),
        )
        val entry = CarryOnItem(
            PlayableItem(item, PlayHandle.Video(item.mediaUrl!!)),
            PlayState.InProgress(120_000, 600_000),
        )
        shown(mapOf(CARRY_ID to pausedOnBar)) {
            LazyColumn { carryOnSection(LibraryCarryOn(listOf(entry))) }
        }

        compose.onNodeWithText(pausedOnBar.words(), useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("device-mark-carry-on")
    }

    private companion object {
        val NARROW_WIDTH = 320.dp
        const val MINI_ID = "mini0000002"
        const val CARRY_ID = "carry000001"
    }
}
