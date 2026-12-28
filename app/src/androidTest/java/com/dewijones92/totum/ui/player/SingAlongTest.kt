package com.dewijones92.totum.ui.player

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.karaoke.SungLine
import com.dewijones92.totum.karaoke.SungPart
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SleepTimerState
import com.dewijones92.totum.theme.DarkColorScheme
import com.dewijones92.totum.theme.LightColorScheme
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.waitForNode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/** All words here are made up. */
class SingAlongTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(playing("one"))
    private var links by mutableStateOf(PlayerLinks())
    private var letters by mutableStateOf(1f)
    private var screen: DpSize? = null

    private class Words(id: String, private val lines: List<SungLine>) : LyricsSource {
        override val itemId = MediaItemId(id)
        override suspend fun load(lengthMs: Long?, withPicture: Boolean): LyricsState = LyricsState.Sung(lines)
    }

    /** Each syllable takes half a second, and a line starts every four. */
    private fun line(number: Int, vararg syllables: String) = SungLine(
        syllables.mapIndexed { i, written ->
            val (text, reading) = written.trimEnd().split('/') + null
            val at = number * LINE_MS + i * SYLLABLE_MS
            SungPart(checkNotNull(text), at, at + SYLLABLE_MS, reading, spaceAfter = written.endsWith(' '))
        },
    )

    private val lamps = listOf(
        line(0, "six ", "blue ", "lamps ", "are ", "by ", "the ", "door"),
        line(1, "the ", "ti", "ger ", "put ", "them ", "on ", "the ", "floor"),
        line(2, "la ", "la ", "la"),
    )
    private val boat = listOf(
        line(0, "錫/xī", "船/chuán", "裝/zhuāng", "滿/mǎn", "熱/rè", "湯/tāng"),
        line(1, "貓/māo", "說/shuō", "它/tā", "很/hěn", "香/xiāng"),
    )

    private fun playing(id: String, at: Long = 0) = PlaybackState(
        itemId = MediaItemId(id),
        title = "Made Up Song $id",
        artist = "Nobody",
        artworkUrl = null,
        contentKind = MediaContentKind.MUSIC,
        isPlaying = false,
        positionMs = at,
        durationMs = 200_000,
        speed = 1f,
    )

    private fun text(id: Int) = compose.activity.getString(id)

    @Composable
    private fun Player() {
        FullPlayerOverlay(
            state = state,
            player = null,
            comments = WatchViewModel.CommentsState.Loaded(emptyList()),
            replies = CommentReplies.None,
            related = WatchViewModel.RelatedState.Loaded(emptyList()),
            watchActions = WatchActions.ReadOnly,
            quality = QualityControl.None,
            sleepTimer = remember { mutableStateOf(SleepTimerState.Off) },
            onDismiss = {},
            onPlayRelated = {},
            onStartSleep = {},
            onStopSleepAfterItem = {},
            onCancelSleep = {},
            onTogglePlayPause = {},
            onSeekTo = {},
            onSeekBackward = {},
            onSeekForward = {},
            onSetSpeed = {},
            onSetSubtitleLanguage = {},
            onMore = {},
            toggles = PlaybackToggles(singer = SingerSwitch(on = true, onSet = {})),
        )
    }

    @Composable
    private fun App() = CompositionLocalProvider(
        LocalPlayerLinks provides links,
        LocalDensity provides Density(LocalDensity.current.density, letters),
    ) { TotumTheme { Player() } }

    private fun open(words: List<SungLine>) {
        links = PlayerLinks(lyrics = Words("one", words))
        compose.setContent {
            val size = screen
            if (size == null) {
                App()
            } else {
                DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) { App() }
            }
        }
        compose.onNodeWithTag(PLAYER_TAB_TAG + PlayerTab.DETAILS.name).performScrollTo().performClick()
        compose.onNodeWithText(text(R.string.sing_along)).performScrollTo().performClick()
        compose.waitForNode(hasTestTag(SUNG_LINE_TAG), WAIT_MS)
        TestShots.take("sing-along-controls-${words.size}")
        compose.onNodeWithTag(SING_ALONG_TAG).performClick()
        compose.waitForIdle()
    }

    private fun at(ms: Long) {
        state = playing("one", ms)
        compose.waitForIdle()
    }

    private fun drawn(line: SungLine) = compose.onNodeWithContentDescription(line.text)

    /** How much of the ink of [line] has the colour of what is sung. */
    private fun sungShareOf(line: SungLine): Float {
        val pixels = drawn(line).captureToImage().toPixelMap()
        var sung = 0
        var waiting = 0
        for (x in 0 until pixels.width) {
            for (y in 0 until pixels.height) {
                if (pixels[x, y].isEither(LightColorScheme.primary, DarkColorScheme.primary)) sung++
                if (pixels[x, y].isEither(LightColorScheme.onSurface, DarkColorScheme.onSurface)) waiting++
            }
        }
        assertTrue("the line is drawn", sung + waiting > 0)
        return sung.toFloat() / (sung + waiting)
    }

    private fun Color.isEither(one: Color, other: Color) = listOf(one, other).any {
        abs(it.red - red) < NEAR && abs(it.green - green) < NEAR && abs(it.blue - blue) < NEAR
    }

    private fun assertShare(expected: ClosedFloatingPointRange<Float>, line: SungLine) {
        val share = sungShareOf(line)
        assertTrue("\"${line.text}\": $share of it is sung, expected $expected", share in expected)
    }

    @Test
    fun theColourFollowsTheSyllablesAndTheNextLineWaits() {
        open(lamps)
        assertShare(0f..0f, lamps[0])

        at(3 * SYLLABLE_MS + SYLLABLE_MS / 2)
        assertShare(0.3f..0.75f, lamps[0])
        assertShare(0f..0f, lamps[1])
        drawn(lamps[0]).assertIsSelected()
        drawn(lamps[1]).assertIsNotSelected()
        TestShots.take("sing-along-half-a-line")

        at(LINE_MS - 1)
        assertShare(1f..1f, lamps[0])
    }

    @Test
    fun aLineKeepsItsPlaceWhenItsTurnComes() {
        open(lamps)
        val before = drawn(lamps[1]).getUnclippedBoundsInRoot()

        at(LINE_MS + SYLLABLE_MS)

        drawn(lamps[1]).assertIsSelected()
        val now = drawn(lamps[1]).getUnclippedBoundsInRoot()
        assertTrue("$before became $now", before == now)
        assertTrue("the third line is above", drawn(lamps[2]).getUnclippedBoundsInRoot().top < now.top)
        TestShots.take("sing-along-second-line")
    }

    @Test
    fun theReadingsOfCharactersStandAboveThemAndBothLinesFit() {
        open(boat)
        at(2 * SYLLABLE_MS + SYLLABLE_MS / 2)
        assertShare(0.2f..0.7f, boat[0])
        assertBothFit(boat)
        TestShots.take("sing-along-readings")
    }

    @Test
    fun longLinesFitWithTheLargestLetters() {
        letters = 2f
        val long = listOf(
            line(0, *"a very long line that somebody wrote about a kettle and seven sleepy spoons ".words()),
            line(1, *"and an extraordinarily uncomplicated word in the line that comes after it ".words()),
        )
        open(long)
        at(5 * SYLLABLE_MS)
        assertBothFit(long)
        TestShots.take("sing-along-long-lines-largest-letters")
    }

    @Test
    fun aPhoneOnItsSideHasBothLinesToo() {
        screen = DpSize(800.dp, 360.dp)
        open(boat)
        at(3 * SYLLABLE_MS)
        assertBothFit(boat)
        TestShots.take("sing-along-on-its-side")
    }

    private fun String.words() = trim().split(' ').map { "$it " }.toTypedArray()

    private fun assertBothFit(lines: List<SungLine>) {
        val screen = compose.onNodeWithTag(SING_ALONG_TAG).getUnclippedBoundsInRoot()
        val above = drawn(lines[0]).getUnclippedBoundsInRoot()
        val below = drawn(lines[1]).getUnclippedBoundsInRoot()
        assertTrue("$above and $below in $screen", above.top >= screen.top && above.bottom <= below.top)
        assertTrue("$below in $screen", below.bottom <= screen.bottom && below.right <= screen.right)
    }

    @Test
    fun theNextSongBringsItsWordsAndBackLeadsToThePlayer() {
        open(lamps)

        links = PlayerLinks(lyrics = Words("two", boat))
        state = playing("two")
        compose.waitForNode(hasContentDescription(boat[0].text), WAIT_MS)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForNode(hasTestTag(PLAYER_TAB_TAG + PlayerTab.DETAILS.name), WAIT_MS)
        compose.onNodeWithTag(SING_ALONG_TAG).assertDoesNotExist()
    }

    @Test
    fun aPictureTakesThePlaceOfTheBigWords() {
        open(lamps)

        state = playing("one").copy(hasVideo = true)

        compose.waitForNode(hasTestTag(PLAYER_TAB_TAG + PlayerTab.DETAILS.name), WAIT_MS)
        compose.onNodeWithTag(SING_ALONG_TAG).assertDoesNotExist()
    }

    private companion object {
        const val SYLLABLE_MS = 500L
        const val LINE_MS = 4_000L
        const val NEAR = 0.02f
        const val WAIT_MS = 10_000L
    }
}
