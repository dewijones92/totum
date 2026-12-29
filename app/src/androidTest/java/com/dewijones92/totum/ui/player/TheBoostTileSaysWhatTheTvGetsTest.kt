package com.dewijones92.totum.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.sending.Comes
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.NewChoice
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.Without
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SubtitleChoice
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TheBoostTileSaysWhatTheTvGetsTest {

    @get:Rule
    val compose = createComposeRule()

    private val tv = Receiver("Plain TV")
    private val original = Sending(to = tv, without = listOf(Without(Extra.BOOST, Why(Reason.THE_ORIGINAL_IS_SENT))))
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
            speed = 1f,
            hasVideo = false,
            volumeBoost = VolumeBoost.EVEN_OUT,
        ),
    )

    @Test
    fun theTileIsOnlyLitWhereTheBoostIsHeard() {
        show()
        says(text(R.string.boost_even_out))

        state = state.copy(castDeviceName = "Plain TV", sending = original)
        says(text(R.string.boost_not_heard_there, "Plain TV", text(R.string.boost_even_out)))
        TestShots.take("boost-not-on-this-tv")

        state = state.copy(sending = Sending(to = tv))
        says(text(R.string.boost_even_out))

        state = state.copy(volumeBoost = VolumeBoost.OFF, sending = original)
        says(text(R.string.boost_off))
    }

    @Test
    fun aTileThatIsNotHeardThereCanStillBePressed() {
        state = state.copy(castDeviceName = "Plain TV", sending = original)
        show()

        compose.onNodeWithText(text(R.string.volume_boost)).performClick()
        compose.onNodeWithText(text(R.string.boost_auto)).performClick()

        assertEquals(VolumeBoost.AUTO, state.volumeBoost)
        says(text(R.string.boost_not_heard_there, "Plain TV", text(R.string.boost_auto)))
    }

    @Test
    fun itSaysWhereANewBoostIsUntilItIsHeard() {
        state = state.copy(castDeviceName = "Plain TV", sending = Sending(to = tv))
        show()

        val words = mapOf(
            Comes.ON_ITS_WAY to R.string.choice_on_its_way,
            Comes.WHEN_IT_PLAYS_ON to R.string.choice_when_it_plays_on,
            Comes.WITH_THE_NEXT_ITEM to R.string.choice_with_the_next_item,
            Comes.NOT_TAKEN to R.string.choice_not_taken,
        )
        words.forEach { (comes, says) ->
            state = state.copy(sending = Sending(to = tv, newChoice = NewChoice(comes, boost = true)))
            says(text(says, "Plain TV", text(R.string.boost_even_out)))
            TestShots.take("boost-${comes.name.lowercase()}")
        }

        state = state.copy(sending = Sending(to = tv, newChoice = NewChoice(Comes.ON_ITS_WAY)))
        says(text(R.string.boost_even_out))
    }

    @Test
    fun skipSilencesSaysItTooAndOnlyForItself() {
        val onItsWay = NewChoice(Comes.ON_ITS_WAY, silences = true)
        state = state.copy(castDeviceName = "Plain TV", skipSilence = true, sending = Sending(tv, newChoice = onItsWay))
        compose.setContent {
            SkipSilenceTile(state.skipSilence, { state = state.copy(skipSilence = it) }, there = state.silencesThere())
        }

        says(text(R.string.choice_on_its_way, "Plain TV", text(R.string.control_on)))
        compose.onNodeWithText(text(R.string.skip_silence)).performClick()
        says(text(R.string.choice_on_its_way, "Plain TV", text(R.string.control_off)))

        state = state.copy(sending = Sending(tv, newChoice = NewChoice(Comes.ON_ITS_WAY, boost = true)))
        says(text(R.string.control_off))
    }

    @Test
    fun theCaptionsSayItToo() {
        val onItsWay = NewChoice(Comes.ON_ITS_WAY, captions = true)
        state = state.copy(castDeviceName = "Plain TV", sending = Sending(tv, newChoice = onItsWay))
        val settings = VideoSettings(QualityControl.None, 1f, {}, listOf(SubtitleChoice("cy", "Cymraeg")), "cy")
        compose.setContent { SubtitleTile(settings, there = state.captionsThere()) }

        says(text(R.string.choice_on_its_way, "Plain TV", "Cymraeg"))
        state = state.copy(sending = Sending(tv))
        says("Cymraeg")
    }

    @Test
    fun aPlayerOfThePiIsNotToldAboutThisPhone() {
        state = state.copy(sending = original)
        val pi = PlayerDestination("pi-tv", "Plain player", "📺", TargetKind.TV, Color.Blue)
        show { tile -> CompositionLocalProvider(LocalPlayerDestination provides pi) { tile() } }

        says(text(R.string.boost_not_heard_on_player, "Plain player", text(R.string.boost_even_out)))
    }

    private fun show(around: @Composable (@Composable () -> Unit) -> Unit = { it() }) {
        val tile = @Composable {
            BoostTile(
                state.volumeBoost,
                onSetBoost = { state = state.copy(volumeBoost = it) },
                there = state.boostThere(),
            )
        }
        compose.setContent { TotumTheme { around(tile) } }
    }

    private fun says(words: String) {
        compose.onNodeWithText(words).assertIsDisplayed()
    }

    private fun text(id: Int, device: String = "", boost: String = ""): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, device, boost)
}
