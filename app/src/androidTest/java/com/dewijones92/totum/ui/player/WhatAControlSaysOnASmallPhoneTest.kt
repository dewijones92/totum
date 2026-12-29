package com.dewijones92.totum.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.sending.Comes
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.NewChoice
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.Without
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SubtitleChoice
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The longest sentences on a phone of 360 by 640, with the largest letters Android has, in both shapes of a tile. */
@RunWith(AndroidJUnit4::class)
class WhatAControlSaysOnASmallPhoneTest {

    @get:Rule
    val compose = createComposeRule()

    private val tv = Receiver("Living room television", SendWay.DLNA)
    private val film = Sending(to = tv, picture = Part.Sent(Shape("AVC")))
    private val leftOut = film.copy(without = listOf(Without(Extra.BOOST, Why(Reason.THE_ORIGINAL_IS_SENT))))
    private var compact by mutableStateOf(true)
    private var state by mutableStateOf(
        PlaybackState(
            itemId = MediaItemId("film"),
            title = "A made-up film",
            artist = null,
            artworkUrl = null,
            kind = MediaKind.VIDEO,
            isPlaying = true,
            positionMs = 0,
            durationMs = 60_000,
            speed = 1.25f,
            hasVideo = false,
            skipSilence = true,
            subtitleLanguage = "cy",
            volumeBoost = VolumeBoost.EVEN_OUT,
            castDeviceName = tv.name,
        ),
    )

    @Test
    fun whatIsLeftOutIsReadWhole() {
        state = state.copy(sending = leftOut)
        show()
        bothShapes("left-out", "it gets the original", "silences aren't cut", "can't do this")
    }

    @Test
    fun howFarAChoiceIsIsReadWhole() {
        show()
        for (comes in listOf(Comes.ON_ITS_WAY, Comes.WITH_THE_NEXT_ITEM, Comes.NOT_TAKEN)) {
            val news = NewChoice(comes, boost = true, silences = true, captions = true)
            state = state.copy(speed = 1f, sending = Sending(to = tv, newChoice = news))
            val words = mapOf(
                Comes.ON_ITS_WAY to "On its way to",
                Comes.WITH_THE_NEXT_ITEM to "gets it with the next",
                Comes.NOT_TAKEN to "did not take this yet",
            )
            val name = comes.name.lowercase().replace('_', '-')
            bothShapes(name, "${words[comes]}.*Even out$", "${words[comes]}.*: 🟢 On$")
        }
    }

    private fun bothShapes(name: String, vararg sentences: String) {
        for (shape in listOf(true, false)) {
            compact = shape
            compose.waitForIdle()
            sentences.forEach(::isReadWhole)
            compose.onNode(says("[Bb]oost"), useUnmergedTree = true).performScrollTo()
            TestShots.take("small-$name-${if (shape) "strip" else "tiles"}")
        }
    }

    private fun says(sentence: String) = SemanticsMatcher("says $sentence") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { Regex(sentence).containsMatchIn(it.text) }
    }

    private fun isReadWhole(sentence: String) {
        val node = compose.onNode(says(sentence), useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        val laidOut = mutableListOf<TextLayoutResult>()
        val asks = node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action
        assertTrue("$sentence was not laid out", asks?.invoke(laidOut) == true)
        assertFalse("$sentence is cut off", laidOut.single().hasVisualOverflow)
    }

    @OptIn(ExperimentalLayoutApi::class)
    private fun show() = compose.setContent {
        val pxPerDp = LocalWindowInfo.current.containerSize.width / WIDTH
        CompositionLocalProvider(LocalDensity provides Density(pxPerDp, LARGEST), LocalCompactTiles provides compact) {
            TotumTheme {
                Surface(Modifier.size(WIDTH.dp, HEIGHT.dp)) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                        FlowRow(horizontalArrangement = GAP, verticalArrangement = GAP) { Tiles() }
                    }
                }
            }
        }
    }

    @Composable
    private fun Tiles() {
        val settings = VideoSettings(QualityControl.None, 1f, {}, listOf(SubtitleChoice("cy", "Cymraeg")), "cy")
        BoostTile(state.volumeBoost, {}, there = state.boostThere())
        SpeedTile(state.speed, {}, there = state.speedThere())
        SkipSilenceTile(state.skipSilence, {}, there = state.silencesThere())
        SubtitleTile(settings, there = state.captionsThere())
    }

    private companion object {
        const val WIDTH = 360f
        const val HEIGHT = 640
        const val LARGEST = 2f
        val GAP = Arrangement.spacedBy(8.dp)
    }
}
