package com.dewijones92.totum.ui

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Plays
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.Step
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.FakeMemory
import com.dewijones92.totum.playback.cast.tv.FakeTvPlayer
import com.dewijones92.totum.playback.cast.tv.StayChoice
import com.dewijones92.totum.playback.cast.tv.TV_ID
import com.dewijones92.totum.playback.cast.tv.TotumTvControl
import com.dewijones92.totum.playback.cast.tv.TvFacts
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvReceiver
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.cast.NEARBY_OPTION_PREFIX
import com.dewijones92.totum.ui.cast.NEARBY_PIN_INPUT_TAG
import com.dewijones92.totum.ui.cast.NEARBY_PIN_RETRY_TAG
import com.dewijones92.totum.ui.cast.WHOSE_TV_ANSWER_PREFIX
import com.dewijones92.totum.ui.cast.WHOSE_TV_LATER_TAG
import com.dewijones92.totum.ui.cast.WhoseTvDialog
import com.dewijones92.totum.ui.player.FULL_PLAYER_TAG
import com.dewijones92.totum.ui.queue.PLAY_ON_ROW_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ATotumTvChosenOnThePhoneTest {

    @get:Rule
    val compose = createComposeRule()

    private val memory = FakeMemory()
    private val receiver = TvReceiver(
        memory = memory,
        facts = { TvFacts(TV_ID, TV, "AVC:1080", 1080) },
        player = FakeTvPlayer(),
        newPin = { PIN },
        onFace = {},
    )

    @After
    fun close() = receiver.stop()

    private fun picture(name: String) {
        compose.waitForIdle()
        TestShots.take(name)
    }

    private fun chooseTheTv() {
        val chip = hasText("▾", substring = true) and hasAnyAncestor(hasTestTag(PLAY_ON_ROW_TAG))
        compose.waitForNode(chip, WAIT_MS)
        compose.onNode(chip).performClick()
        compose.waitForNode(hasTestTag(NEARBY_OPTION_PREFIX + ID), WAIT_MS)
    }

    private fun type(pin: String) {
        compose.waitForNode(hasTestTag(NEARBY_PIN_INPUT_TAG), WAIT_MS)
        compose.onNodeWithTag(NEARBY_PIN_INPUT_TAG).performTextInput(pin)
        if (pin == PIN) picture("phone-totum-tv-pin")
        compose.onNodeWithTag(WHOSE_TV_ANSWER_PREFIX + "visit").performScrollTo().performClick()
    }

    @Test
    fun aTotumTvIsChosenPairedAndSaysHowItGoes() {
        val controller = FakePlaybackController(player = compose.runOnUiThread { StubPlayer() })
        val container = FakeAppContainer(playbackController = controller)
        container.nearbyScanner.mutableDevices.value = listOf(
            DiscoveredDevice(
                id = ID,
                name = TV,
                host = "127.0.0.1",
                port = receiver.start(0),
                protocol = DiscoveredProtocol.TOTUM_TV,
                deviceId = TV_ID,
                requiresPairing = true,
            ),
        )
        val openPlayer = mutableIntStateOf(0)
        compose.setContent { TotumTheme { AppShell(container, openPlayerRequest = openPlayer.intValue) } }

        chooseTheTv()
        picture("phone-totum-tv-in-the-list")
        compose.onNodeWithTag(NEARBY_OPTION_PREFIX + ID).performClick()
        type("111111")
        compose.waitForNode(hasText("❌ That is not the TV's PIN"), WAIT_MS)
        picture("phone-totum-tv-wrong-pin")
        compose.onNodeWithTag(NEARBY_PIN_RETRY_TAG).performClick()
        type(PIN)
        compose.waitUntil(WAIT_MS) { controller.nearbyConnects.size == 1 }
        assertEquals(TV_ID, controller.nearbyConnects.single().first.deviceId)
        assertTrue(container.nearbyDevices.isPaired(container.nearbyScanner.devices.value.single()))
        assertNotNull("the TV knows that it is a visit", memory.phones().single().visit)

        compose.runOnIdle { controller.emitState(playing) }
        compose.waitForNode(hasText("📺 Picture and sound play, only the sound converted, on $TV"), WAIT_MS)
        picture("phone-totum-tv-playing-below")
        compose.runOnIdle { openPlayer.intValue = 1 }
        compose.waitForNode(hasTestTag(FULL_PLAYER_TAG), WAIT_MS)
        picture("phone-totum-tv-playing")
        compose.runOnIdle { controller.emitState(playing.copy(isPlaying = false, wantsToPlay = false)) }
        picture("phone-totum-tv-paused")

        val why = TotumTvControl.wordsFor(TvFailure(TvFailure.Kind.PICTURE, "HEVC 10-bit 2160p"))
        val failed = sending(StepState.Failed(why.onTheCard))
        compose.runOnIdle {
            controller.emitState(playing.copy(isPlaying = false, wantsToPlay = false, sending = failed))
        }
        compose.waitForNode(hasText(why.inFull.removeSuffix("."), substring = true), WAIT_MS)
        picture("phone-totum-tv-failure")
    }

    @Test
    fun aTvPairedBeforeTheQuestionIsAskedAboutWithTwoAnswersAndNotNow() {
        val answers = mutableListOf<StayChoice?>()
        val tv = DiscoveredDevice(ID, TV, "127.0.0.1", 8766, DiscoveredProtocol.TOTUM_TV, deviceId = TV_ID)
        compose.setContent { TotumTheme { WhoseTvDialog(tv) { answers += it } } }

        compose.waitForNode(hasText("Whose TV is $TV?", substring = true), WAIT_MS)
        picture("phone-totum-tv-whose")
        listOf("mine", "visit").forEach {
            compose.onNodeWithTag(WHOSE_TV_ANSWER_PREFIX + it).performScrollTo().performClick()
        }
        compose.onNodeWithTag(WHOSE_TV_LATER_TAG).performClick()

        compose.runOnIdle { assertEquals(listOf(StayChoice.MINE, StayChoice.VISIT, null), answers) }
    }

    private fun sending(plays: StepState) = Sending(
        itemId = "a-film",
        to = Receiver(TV, SendWay.TOTUM_TV, plays = Plays.SaidByIt(listOf(Shape("AVC", height = 1080)))),
        steps = (StepKind.OF_THE_DEVICE + StepKind.OF_AN_ITEM).map { kind ->
            Step(kind, if (kind == StepKind.PLAYING) plays else StepState.Done())
        },
        picture = Part.Sent(Shape("AVC", height = 1080), Made.AsItIs),
        sound = Part.Sent(Shape("AAC"), Made.Converted(Shape("AC-3"), Why(Reason.NEARLY_EVERY_DEVICE_PLAYS_IT))),
    )

    private val playing = PlaybackState(
        itemId = MediaItemId("a-film"),
        title = "A test film",
        artist = "Totum",
        artworkUrl = null,
        isPlaying = true,
        positionMs = 61_000,
        durationMs = 600_000,
        speed = 1f,
        hasVideo = true,
        wantsToPlay = true,
        onCastDevice = true,
        castDeviceName = TV,
        sending = sending(StepState.Done()),
    )

    private companion object {
        const val TV = "A test TV"
        const val ID = "totum-tv-$TV_ID"
        const val PIN = "246810"
        const val WAIT_MS = 20_000L
    }
}
