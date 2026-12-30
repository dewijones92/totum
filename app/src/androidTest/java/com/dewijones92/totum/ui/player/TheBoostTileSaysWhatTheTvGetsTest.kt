package com.dewijones92.totum.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.domain.MediaContentKind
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
        says(notThere(R.string.player_unavailable_original, text(R.string.boost_even_out)))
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
        says(notThere(R.string.player_unavailable_original, text(R.string.boost_auto)))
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
            TestShots.take("boost-${comes.name.lowercase().replace('_', '-')}")
        }

        state = state.copy(sending = Sending(to = tv, newChoice = NewChoice(Comes.ON_ITS_WAY)))
        says(text(R.string.boost_even_out))
    }

    @Test
    fun skipSilencesSaysItTooAndOnlyForItself() {
        val onItsWay = Sending(to = tv, newChoice = NewChoice(Comes.ON_ITS_WAY, silences = true))
        state = state.copy(castDeviceName = "Plain TV", skipSilence = true, sending = onItsWay)
        compose.setContent {
            SkipSilenceTile(state.skipSilence, { state = state.copy(skipSilence = it) }, there = state.silencesThere())
        }

        says(text(R.string.choice_on_its_way, "Plain TV", text(R.string.control_on)))
        compose.onNodeWithText(text(R.string.skip_silence)).performClick()
        says(text(R.string.choice_on_its_way, "Plain TV", text(R.string.control_off)))

        state = state.copy(sending = Sending(to = tv, newChoice = NewChoice(Comes.ON_ITS_WAY, boost = true)))
        says(text(R.string.control_off))
    }

    @Test
    fun theCaptionsSayItToo() {
        val onItsWay = NewChoice(Comes.ON_ITS_WAY, captions = true)
        state = state.copy(castDeviceName = "Plain TV", sending = Sending(to = tv, newChoice = onItsWay))
        val settings = VideoSettings(QualityControl.None, 1f, {}, listOf(SubtitleChoice("cy", "Cymraeg")), "cy")
        compose.setContent { SubtitleTile(settings, there = state.captionsThere()) }

        says(text(R.string.choice_on_its_way, "Plain TV", "Cymraeg"))
        state = state.copy(sending = Sending(to = tv))
        says("Cymraeg")
    }

    @Test
    fun theSpeedSaysWhereItIsNotPlayed() {
        val overDlna = Sending(to = tv.copy(way = SendWay.DLNA))
        state = state.copy(speed = 1.5f, castDeviceName = "Plain TV", sending = overDlna)
        compose.setContent { SpeedTile(state.speed, { state = state.copy(speed = it) }, there = state.speedThere()) }

        says(notThere(R.string.player_unavailable_not_offered, "1.5x"))
        TestShots.take("speed-not-on-this-tv")

        state = state.copy(sending = Sending(to = tv.copy(way = SendWay.CHROMECAST)))
        says("1.5x")
        state = state.copy(speed = 3f)
        says(notThere(R.string.player_unavailable_that_speed, "3x"))
        compose.onNodeWithText(text(R.string.playback_speed)).performClick()
        compose.onNodeWithText("2x").performClick()
        says("2x")
    }

    @Test
    fun silencesAndCaptionsSayWhyTheyAreNotThere() {
        val film = Sending(to = tv.copy(way = SendWay.TOTUM_TV), picture = Part.Sent(Shape("AVC")))
        state = state.copy(castDeviceName = "Plain TV", skipSilence = true, subtitleLanguage = "cy", sending = film)
        val settings = VideoSettings(QualityControl.None, 1f, {}, listOf(SubtitleChoice("cy", "Cymraeg")), "cy")
        compose.setContent {
            Column {
                SkipSilenceTile(state.skipSilence, {}, there = state.silencesThere())
                SubtitleTile(settings, there = state.captionsThere())
            }
        }

        says(notThere(R.string.player_unavailable_picture, text(R.string.control_on)))
        says(notThere(R.string.player_unavailable_not_offered, "Cymraeg"))

        state = state.copy(sending = Sending(to = tv))
        says(text(R.string.control_on))
        says("Cymraeg")
    }

    @Test
    fun allOfThemAreLitOnlyWhereTheChoiceCounts() {
        val settings = VideoSettings(QualityControl.None, 1f, {}, listOf(SubtitleChoice("cy", "Cymraeg")), "cy")
        state = state.copy(castDeviceName = "Plain TV", skipSilence = true, subtitleLanguage = "cy")
        state = state.copy(sending = Sending(to = tv))
        compose.setContent {
            Column {
                BoostTile(state.volumeBoost, {}, Modifier.height(TALL), there = state.boostThere())
                SkipSilenceTile(state.skipSilence, {}, Modifier.height(TALL), there = state.silencesThere())
                SubtitleTile(settings, Modifier.height(TALL), there = state.captionsThere())
            }
        }
        val lit = coloursOfTheTiles()
        assertEquals("$lit", 1, lit.size)

        for (comes in Comes.entries) {
            val news = NewChoice(comes, boost = true, silences = true, captions = true)
            state = state.copy(sending = Sending(to = tv, newChoice = news))
            val colours = coloursOfTheTiles()
            assertEquals("$comes: $colours", 1, colours.size)
            val comesNow = comes == Comes.ON_ITS_WAY || comes == Comes.UNKNOWN
            assertEquals("$comes: lit is $lit and it is $colours", comesNow, colours == lit)
            compose.onNodeWithText(text(R.string.skip_silence)).assertIsOn()
        }
    }

    private fun coloursOfTheTiles(): Set<Color> =
        listOf(R.string.volume_boost, R.string.skip_silence, R.string.subtitles).map { label ->
            val pixels = compose.onNodeWithText(text(label)).captureToImage().toPixelMap()
            pixels[EDGE, pixels.height / 2]
        }.toSet()

    @Test
    fun aPlayerOfThePiIsNotToldAboutThisPhone() {
        state = state.copy(sending = original)
        val pi = PlayerDestination("pi-tv", "Plain player", "📺", TargetKind.TV, Color.Blue)
        show { tile -> CompositionLocalProvider(LocalPlayerDestination provides pi) { tile() } }

        val why = text(R.string.player_unavailable_original, "Plain player")
        says(text(R.string.choice_left_out_on_player, why, text(R.string.boost_even_out)))
    }

    @Test
    fun aSongSaysWhetherItHasOneLevel() {
        val song = state.copy(kind = MediaKind.PODCAST, contentKind = MediaContentKind.MUSIC, songLufs = -22.0)
        state = song
        show()
        says(text(R.string.boost_one_level_for_the_song))
        TestShots.take("boost-one-level-for-the-song")

        state = song.copy(songLufs = null)
        says(text(R.string.boost_song_as_for_talk, text(R.string.boost_even_out)))
        TestShots.take("boost-song-as-for-talk")

        state = song.copy(volumeBoost = VolumeBoost.OFF)
        says(text(R.string.boost_off))

        state = song.copy(castDeviceName = "Plain TV")
        says(text(R.string.boost_even_out))
    }

    private fun notThere(why: Int, setting: String) =
        text(R.string.choice_left_out_there, text(why, "Plain TV"), setting)

    private fun show(around: @Composable (@Composable () -> Unit) -> Unit = { it() }) {
        val tile = @Composable {
            BoostTile(
                state.volumeBoost,
                onSetBoost = { state = state.copy(volumeBoost = it) },
                there = state.boostThere(),
                onThisSong = state.boostOnThisSong(),
            )
        }
        compose.setContent { TotumTheme { around(tile) } }
    }

    private fun says(words: String) {
        compose.onNodeWithText(words).assertIsDisplayed()
    }

    private fun text(id: Int, device: String = "", boost: String = ""): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, device, boost)

    private companion object {
        const val EDGE = 4
        val TALL = 120.dp
    }
}
