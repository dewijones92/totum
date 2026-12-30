package com.dewijones92.totum.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.FakeMemory
import com.dewijones92.totum.playback.cast.tv.FakeTvPlayer
import com.dewijones92.totum.playback.cast.tv.TV_ID
import com.dewijones92.totum.playback.cast.tv.TvFacts
import com.dewijones92.totum.playback.cast.tv.TvReceiver
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.cast.LET_TV_IN_DIALOG_TAG
import com.dewijones92.totum.ui.cast.LET_TV_IN_LATER_TAG
import com.dewijones92.totum.ui.cast.LET_TV_IN_PREFIX
import com.dewijones92.totum.ui.cast.LET_TV_IN_YES_TAG
import com.dewijones92.totum.ui.cast.NEARBY_OPTION_PREFIX
import com.dewijones92.totum.ui.cast.NEARBY_PIN_INPUT_TAG
import com.dewijones92.totum.ui.cast.SOUND_ONLY_DIALOG_TAG
import com.dewijones92.totum.ui.cast.SOUND_ONLY_PHONE_TAG
import com.dewijones92.totum.ui.cast.TV_WAY_HOME_PREFIX
import com.dewijones92.totum.ui.cast.TV_WAY_PHONE_PREFIX
import com.dewijones92.totum.ui.cast.WHOSE_TV_ANSWER_PREFIX
import com.dewijones92.totum.ui.queue.PLAY_ON_ROW_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** From the PIN to a TV that plays from home, on the phone's own screens and with the real Totum TV. */
class ATvIsLetInOnThePhoneTest {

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
    private val far = TargetState(Target(TV_ID, TV, TargetKind.TV, fromAnywhere = true, soundOnly = true))

    /** The home server lists the TV once it was let in. */
    private inner class Pi : TargetsApi {
        override suspend fun targets(): HomeAnswer<TargetsAnswer> =
            HomeAnswer.Ok(TargetsAnswer(listOf(far).filter { memory.phones().any { it.home != null } }))

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
    }

    private val controller = FakePlaybackController(player = compose.runOnUiThread { StubPlayer() })
    private val container = FakeAppContainer(playbackController = controller, targetsApi = Pi())

    @After
    fun close() = receiver.stop()

    private fun picture(name: String) {
        compose.waitForIdle()
        TestShots.take(name)
    }

    private fun openTheList() {
        val chip = hasText("▾", substring = true) and hasAnyAncestor(hasTestTag(PLAY_ON_ROW_TAG))
        compose.waitForNode(chip, WAIT_MS)
        compose.onNode(chip).performClick()
        compose.waitForNode(hasTestTag(NEARBY_OPTION_PREFIX + ID), WAIT_MS)
    }

    private fun pairAsAVisit() {
        container.homeForTvs = "http://localhost:1"
        container.nearbyScanner.mutableDevices.value = listOf(
            DiscoveredDevice(ID, TV, "127.0.0.1", receiver.start(0), DiscoveredProtocol.TOTUM_TV, deviceId = TV_ID),
        )
        compose.setContent { TotumTheme { AppShell(container) } }
        openTheList()
        compose.onNodeWithTag(NEARBY_OPTION_PREFIX + ID).performClick()
        compose.waitForNode(hasTestTag(NEARBY_PIN_INPUT_TAG), WAIT_MS)
        compose.onNodeWithTag(NEARBY_PIN_INPUT_TAG).performTextInput(PIN)
        compose.onNodeWithTag(WHOSE_TV_ANSWER_PREFIX + "visit").performScrollTo().performClick()
        compose.waitForNode(hasTestTag(LET_TV_IN_DIALOG_TAG), WAIT_MS)
    }

    @Test
    fun aVisitedTvIsLetInAfterThePinAndThenBothWaysAreInItsRow() {
        pairAsAVisit()
        picture("phone-tv-let-in-after-the-pin")
        compose.onNodeWithTag(LET_TV_IN_YES_TAG).performClick()
        compose.waitUntil(WAIT_MS) { container.targets.options.value.any { it.id == TV_ID } }
        assertEquals("what was chosen went on meanwhile", 1, controller.nearbyConnects.size)

        openTheList()
        compose.waitForNode(hasText("Choose how it plays", substring = true), WAIT_MS)
        compose.onNodeWithTag(TV_WAY_PHONE_PREFIX + ID).assertIsDisplayed()
        picture("phone-tv-both-ways")
        compose.onNodeWithTag(TV_WAY_HOME_PREFIX + ID).performClick()
        compose.waitUntil(WAIT_MS) { container.targets.selected.value == TV_ID }
        openTheList()
        compose.waitForNode(hasText("plays from home, as last time", substring = true), WAIT_MS)
        picture("phone-tv-way-of-last-time")
        compose.onNodeWithTag(NEARBY_OPTION_PREFIX + ID).performClick()

        compose.runOnIdle { assertTrue(container.targets.take(films, QueueMode.PLAY, null, null)) }
        compose.waitForNode(hasTestTag(SOUND_ONLY_DIALOG_TAG), WAIT_MS)
        picture("phone-tv-film-only-sound")
        compose.onNodeWithTag(SOUND_ONLY_PHONE_TAG).performClick()
        compose.waitUntil(WAIT_MS) { controller.nearbyConnects.size == 2 }
        compose.waitUntil(WAIT_MS) {
            container.playbackQueue.state.value.entries.map { it.item.item.id } == films.map { it.item.id }
        }
    }

    @Test
    fun afterNotNowTheButtonIsInTheRowAndAsksAgain() {
        pairAsAVisit()
        compose.onNodeWithTag(LET_TV_IN_LATER_TAG).performClick()
        openTheList()
        compose.waitForNode(hasTestTag(LET_TV_IN_PREFIX + ID), WAIT_MS)
        picture("phone-tv-let-in-button")
        assertTrue(compose.onAllNodesWithTag(TV_WAY_HOME_PREFIX + ID).fetchSemanticsNodes().isEmpty())
        assertEquals("no token without a yes", emptyList<String>(), container.signedInDevices.asked)

        compose.onNodeWithTag(LET_TV_IN_PREFIX + ID).performClick()

        compose.waitForNode(hasTestTag(LET_TV_IN_DIALOG_TAG), WAIT_MS)
    }

    private val films = listOf("a-film", "b-film").map { id ->
        PlayableItem(
            MediaItem(MediaItemId(id), SourceId("films"), "A test film", publishedAt = null, duration = null),
            PlayHandle.Video(HttpUrl.of("https://example.com/watch/$id")),
        )
    }

    private companion object {
        const val TV = "A test TV"
        const val ID = "totum-tv-$TV_ID"
        const val PIN = "246810"
        const val WAIT_MS = 20_000L
    }
}
