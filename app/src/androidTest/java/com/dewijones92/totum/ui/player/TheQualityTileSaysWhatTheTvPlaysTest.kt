package com.dewijones92.totum.ui.player

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.targets.PlayerFeature
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.Unavailable
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.video.VideoQuality
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TheQualityTileSaysWhatTheTvPlaysTest {

    @get:Rule
    val compose = createComposeRule()

    private val connecting = Sending(to = Receiver("Plain TV", SendWay.CHROMECAST))

    private var state by mutableStateOf(
        PlaybackState(
            itemId = MediaItemId("a"),
            title = "Tin Stork",
            artist = null,
            artworkUrl = null,
            kind = MediaKind.VIDEO,
            isPlaying = true,
            positionMs = 0,
            durationMs = 60_000,
            speed = 1f,
            hasVideo = true,
        ),
    )

    private var quality by mutableStateOf(
        QualityControl(listOf(1080, 720, 360).map(::rung), selectedId = "720", onSelect = {}),
    )

    private fun rung(height: Int) =
        VideoQuality("$height", "${height}p", height, HttpUrl.of("https://x.test/$height"), audioUrl = null)

    private fun sent(height: Int, now: Int? = null) =
        connecting.copy(picture = Part.Sent(Shape("AVC", height = height), heightNow = now))

    @Test
    fun onAnotherDeviceItIsWhatPlaysThereAndNotThePickOfThisPhone() {
        compose.setContent { TotumTheme { QualityTile(quality, state.qualityThere(quality)) } }
        says("720p")

        state = state.copy(castDeviceName = "Plain TV", sending = connecting)
        says(text(R.string.quality_best_there))

        state = state.copy(sending = sent(1080))
        says(text(R.string.quality_plays, 1080))

        quality = quality.copy(atMostThere = 720)
        state = state.copy(sending = sent(720))
        says(text(R.string.quality_at_most, 720))

        state = state.copy(sending = sent(720, now = 360))
        says(text(R.string.quality_at_most_and_plays, 720, 360))
        TestShots.take("quality-at-most-on-a-tv")

        val onlySound = Part.LeftOut(Why(Reason.ONLY_SOUND_WAS_ASKED_FOR))
        state = state.copy(sending = connecting.copy(picture = onlySound))
        val why = text(R.string.player_unavailable_only_sound, "Plain TV")
        says(text(R.string.choice_left_out_there, why, text(R.string.quality_at_most, 720)))
    }

    @Test
    fun whatThePlayerOfThePiCannotDoIsNotOfferedByTheBoostOrByListen() {
        val cannot = Unavailable.NOT_OFFERED_BY_DEVICE
        val unavailable = mapOf(PlayerFeature.BOOST to cannot, PlayerFeature.LISTEN_OR_WATCH to cannot)
        val player = PlayerDestination("pi-tv", "Den TV", "📺", TargetKind.TV, Color.Red)
        var listen by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalPlayerDestination provides player, LocalUnavailable provides unavailable) {
                TotumTheme {
                    if (listen) {
                        ListenWatchToggle(quality.copy(canListen = true), hasVideo = true)
                    } else {
                        BoostTile(VolumeBoost.EVEN_OUT, {}, there = state.boostThere())
                    }
                }
            }
        }

        says(text(R.string.player_unavailable_not_offered, "Den TV"))
        listen = true
        says(text(R.string.player_unavailable_not_offered, "Den TV"))
    }

    @Test
    fun fastStartSaysWhereItDoesNothing() {
        var counts by mutableStateOf(true)
        compose.setContent { TotumTheme { FastStartTile(checked = true, counts = counts, onChange = {}) } }

        says(text(R.string.sabr_playback_detail))
        counts = false
        says(text(R.string.sabr_playback_not_here))
    }

    private fun says(words: String) {
        compose.onNodeWithText(words, substring = true).assertIsDisplayed()
    }

    private fun text(id: Int, first: Any = "", second: Any = ""): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, first, second)
}
