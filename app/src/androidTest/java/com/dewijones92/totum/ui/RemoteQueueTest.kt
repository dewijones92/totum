package com.dewijones92.totum.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.targets.NoCaptions
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetCaptions
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetTrouble
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.data.targets.TroubleKind
import com.dewijones92.totum.data.targets.VolumeMode
import com.dewijones92.totum.data.targets.switchOffBox
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.SendingText
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.Step
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.targets.ContextTargetWords
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.queue.JUMP_TO_PLAYING_TAG
import com.dewijones92.totum.ui.queue.NO_CAPTIONS_TAG
import com.dewijones92.totum.ui.queue.QUEUE_LIST_TAG
import com.dewijones92.totum.ui.queue.QueueScreen
import com.dewijones92.totum.ui.queue.REMOTE_CARD_TAG
import com.dewijones92.totum.ui.queue.REMOTE_HEADING_TAG
import com.dewijones92.totum.ui.queue.REMOTE_QUEUE_HEADING_TAG
import com.dewijones92.totum.ui.queue.REMOTE_VOLUME_TAG
import com.dewijones92.totum.ui.queue.SWATCH_TAG_PREFIX
import com.dewijones92.totum.ui.queue.TargetStrip
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class RemoteQueueTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = mainThreadScope()

    @After
    fun stop() = scope.cancel()

    private class Pi(var targets: List<TargetState>) : TargetsApi {
        val controls = CopyOnWriteArrayList<TargetControl>()
        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(targets, queueEdits = QueueEdit.VERSION))
        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
            controls += control
            return HomeAnswer.No("unused")
        }
    }

    private fun item(id: String, title: String) =
        BackupItem(
            id,
            "feed",
            title,
            mediaUrl = "https://example.com/$id.mp3",
            contentKind = "STANDARD",
            playbackType = "AUDIO",
        )

    private val tv = TargetState(
        Target("lg-tv", "LG TV", TargetKind.TV),
        entries = listOf(TargetEntry(item("a", "Episode one")), TargetEntry(item("b", "Episode two"))),
        at = 0,
        playing = true,
        positionMs = 125_000,
        durationMs = 600_000,
    )

    private lateinit var container: FakeAppContainer
    private val repo get() = container.targets

    private fun show(state: TargetState): Pi = render(state) { QueueScreen(container) }

    private fun showStrip(state: TargetState): Pi = render(state) {
        val shown = repo.targets.collectAsStateWithLifecycle().value.firstOrNull { it.target.id == "lg-tv" }
            ?: return@render
        TargetStrip(repo, shown, Color.Blue, switchOff = switchOffBox(shown.sleep, saved = false), onSwitchOff = {})
    }

    private fun render(state: TargetState, content: @Composable () -> Unit): Pi {
        val pi = Pi(listOf(state))
        container = FakeAppContainer(
            applicationScope = scope,
            targetsApi = pi,
            targetWords = ContextTargetWords(context),
        )
        repo.select("lg-tv")
        compose.setContent { TotumTheme { content() } }
        runBlocking { repo.refresh("test") }
        compose.waitUntil(WAIT_MS) { repo.targets.value.isNotEmpty() }
        compose.waitForIdle()
        hold()
        return pi
    }

    @Test
    fun aDeviceOfThePiSaysWhatIsHappeningInTheSameSentenceAsThePhonesOwn() {
        val asItIs = Part.Sent(Shape(), Made.AsItIs)
        val plays = Sending(
            "a",
            Receiver("LG TV", SendWay.DLNA),
            steps = listOf(Step(StepKind.PLAYING, StepState.Done(3_000))),
            picture = asItIs,
            sound = asItIs,
        )
        showStrip(tv.copy(sendingText = SendingText.write(plays)))

        compose.onNodeWithText(context.getString(R.string.sending_now_as_it_is, "LG TV")).assertIsDisplayed()
    }

    @Test
    fun aFilmWithOnlyPictureSubtitlesSaysWhyThereIsNoButton() {
        showStrip(tv.copy(captions = TargetCaptions(whyNone = NoCaptions.PICTURE_ONLY.name)))

        compose.onNodeWithTag(NO_CAPTIONS_TAG).assertTextEquals(
            "💬 No subtitles: this film only has picture ones, which LG TV can't show",
        )
        TestShots.take("tv-has-no-subtitles")
    }

    @Test
    fun aFilmWithSubtitlesOrAPiThatDoesNotSayExplainsNothing() {
        showStrip(tv.copy(captions = TargetCaptions(offered = listOf("en"), whyNone = NoCaptions.PICTURE_ONLY.name)))

        compose.onAllNodesWithTag(NO_CAPTIONS_TAG).assertCountEquals(0)
    }

    private fun scrollToTheStatus() =
        compose.scrollListToTopUntil(hasTestTag(REMOTE_HEADING_TAG), hasTestTag(QUEUE_LIST_TAG), WAIT_MS)

    private fun hold() {
        val ms = InstrumentationRegistry.getArguments().getString("holdMs")?.toLongOrNull() ?: 0
        if (ms > 0) Thread.sleep(ms)
    }

    @Test
    fun tappingThePlayingRowDoesNotRestartItAndAnotherRowJumpsByItsId() {
        val pi = show(tv)

        compose.onNodeWithText("Episode one").performClick()
        Thread.sleep(SETTLE_MS)
        assertTrue("the playing row sent ${pi.controls}", pi.controls.isEmpty())

        compose.onNodeWithText("Episode two").performClick()
        compose.waitUntil(WAIT_MS) { pi.controls.isNotEmpty() }

        assertEquals(TargetAction.JUMP, pi.controls.single().action)
        assertEquals("b", pi.controls.single().itemId)
        assertEquals(1, pi.controls.single().index)
    }

    @Test
    fun aPausedDeckPlaysWhenItsCurrentRowIsTapped() {
        val pi = show(tv.copy(playing = false))

        compose.onNodeWithText("Episode one").performClick()
        compose.waitUntil(WAIT_MS) { pi.controls.isNotEmpty() }

        assertEquals(TargetAction.PLAY, pi.controls.single().action)
    }

    @Test
    fun theProblemIsInThePhonesOwnWords() {
        show(tv.copy(playing = false, trouble = TargetTrouble(TroubleKind.NOT_CONNECTED), problem = "plain Pi text"))
        scrollToTheStatus()

        compose.onNodeWithText("📶 Couldn't reach LG TV: it isn't connected (off or out of range)").assertIsDisplayed()
    }

    @Test
    fun theHeadingNamesTheDeviceAndItsLinkStateInTheScreensOwnTextColour() {
        show(tv.copy(linked = true))
        scrollToTheStatus()

        compose.onNodeWithTag(REMOTE_HEADING_TAG).assertTextEquals("▶️ Playing on LG TV · 🟢 Linked")
        TestShots.take("remote-page-linked")
    }

    @Test
    fun aDeviceThatIsAsleepSaysSoInItsHeading() {
        show(tv.copy(playing = false, power = TargetPower.ASLEEP))
        scrollToTheStatus()

        compose.onNodeWithTag(REMOTE_HEADING_TAG).assertTextEquals("⏸️ Paused at 2:05 on LG TV · 💤 Off")
    }

    @Test
    fun theStatusCardIsSlimAndHasNoSecondSetOfPlayerControls() {
        show(tv)
        scrollToTheStatus()

        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot.height
        val card = compose.onNodeWithTag(REMOTE_CARD_TAG).fetchSemanticsNode().boundsInRoot.height
        val row = compose.onNodeWithText("Episode one").fetchSemanticsNode().boundsInRoot
        assertTrue("the card takes ${card / screen} of the screen", card / screen < MAX_CARD_SHARE)
        assertTrue("a queue row is on screen with the card", row.bottom <= screen)
        listOf(R.string.repeat, R.string.skip_silence, R.string.volume_boost, R.string.sleep_timer).forEach { label ->
            assertEquals(
                "the page has no ${text(label)} tile of its own",
                0,
                compose.onAllNodesWithContentDescription(text(label)).fetchSemanticsNodes().size,
            )
        }
        assertEquals(
            0,
            compose.onAllNodesWithContentDescription(text(R.string.seek_back)).fetchSemanticsNodes().size
        )
        TestShots.take("remote-page-status-card")
    }

    @Test
    fun theColourSwatchesAreBigEnoughToHit() {
        show(tv)
        scrollToTheStatus()
        compose.onNodeWithText(text(R.string.target_colour)).performClick()
        compose.waitForIdle()

        val density = compose.density.density
        TargetColours.palette.indices.forEach { index ->
            val box = compose.onNodeWithTag(SWATCH_TAG_PREFIX + index).fetchSemanticsNode().boundsInRoot
            assertTrue("swatch $index is ${box.width / density}dp wide", box.width / density >= MIN_SWATCH_DP)
            assertTrue("swatch $index is ${box.height / density}dp tall", box.height / density >= MIN_SWATCH_DP)
        }
    }

    @Test
    fun theQueueIsHeadedWithTheDeviceAndHowManyItemsAreStillToComeAfterTheCurrentOne() {
        val ids = listOf("a", "b", "c", "d", "e")
        show(tv.copy(entries = ids.map { TargetEntry(item(it, "Episode $it")) }, at = 2))
        scrollToTheStatus()

        compose.onNodeWithTag(REMOTE_QUEUE_HEADING_TAG).assertTextEquals("📋 Up next on LG TV · 2")
    }

    @Test
    fun theVolumeLineIsAnIconAPercentageAndAShortLabelWithTheReasonBehindAnInfoTap() {
        showStrip(tv.copy(volume = 54, volumeMode = VolumeMode.HARDWARE))

        compose.onNodeWithTag(REMOTE_VOLUME_TAG).assertTextContains("54%")
        compose.onNodeWithTag(REMOTE_VOLUME_TAG).assertTextContains("Speaker")
        assertEquals(
            "the long reason is not on the line",
            0,
            compose.onAllNodesWithText(text(R.string.target_volume_why_speaker)).fetchSemanticsNodes().size,
        )

        compose.onNodeWithContentDescription(text(R.string.target_volume_why)).performClick()

        compose.onNodeWithText(text(R.string.target_volume_why_speaker)).assertIsDisplayed()
    }

    @Test
    fun theSoftwareVolumeSaysWhyItIsNotTheSpeakersOwn() {
        showStrip(tv.copy(volume = 30, volumeMode = VolumeMode.SOFTWARE))

        compose.onNodeWithTag(REMOTE_VOLUME_TAG).assertTextContains("Totum")
        compose.onNodeWithContentDescription(text(R.string.target_volume_why)).performClick()
        compose.onNodeWithText(text(R.string.target_volume_why_software)).assertIsDisplayed()
    }

    @Test
    fun aVolumeNobodyKnowsTheKindOfShowsOnlyThePercentageAndNoNotKnownLabel() {
        showStrip(tv.copy(volume = 16, volumeMode = null))

        compose.onNodeWithTag(REMOTE_VOLUME_TAG).assertTextContains("16%")
        assertEquals(
            0,
            compose.onAllNodesWithText("Not known", substring = true).fetchSemanticsNodes().size,
        )
    }

    @Test
    fun theStatusCardHasAnIconOnlyStopAndNoSecondPlay() {
        val pi = show(tv)
        scrollToTheStatus()

        assertEquals(0, compose.onAllNodesWithContentDescription(text(R.string.play)).fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription(text(R.string.target_stop)).performClick()
        compose.waitUntil(WAIT_MS) { pi.controls.isNotEmpty() }

        assertEquals(TargetAction.STOP, pi.controls.single().action)
        assertEquals(
            "no emoji-and-word Stop button any more",
            0,
            compose.onAllNodesWithText("⏹️ " + text(R.string.target_stop)).fetchSemanticsNodes().size,
        )
    }

    private fun longQueue(playingAt: Int): TargetState {
        val entries = (0 until LONG_QUEUE).map { index ->
            val group = if (index in EARLY_GROUP) "g1" else null
            TargetEntry(item("e$index", "Episode $index"), groupId = group, groupTitle = group?.let { "Season one" })
        }
        return tv.copy(entries = entries, at = playingAt)
    }

    @Test
    fun theRemoteQueueOpensOnThePlayingRowAndSendsTheTargetNothing() {
        val pi = show(longQueue(playingAt = FAR))
        compose.waitForIdle()

        compose.onNodeWithText("Episode $FAR").assertIsDisplayed()
        Thread.sleep(SETTLE_MS)
        assertTrue("opening the queue sent ${pi.controls}", pi.controls.isEmpty())
    }

    @Test
    fun theTargetButtonScrollsTheRemoteQueueToThePlayingRowAndSendsTheTargetNothing() {
        val pi = show(longQueue(playingAt = FAR))
        compose.waitForIdle()
        compose.onNodeWithTag(QUEUE_LIST_TAG).performScrollToIndex(0)
        compose.waitForIdle()
        compose.onAllNodesWithText("Episode $FAR").assertCountEquals(0)

        compose.onNodeWithTag(JUMP_TO_PLAYING_TAG).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Episode $FAR").assertIsDisplayed()
        Thread.sleep(SETTLE_MS)
        assertTrue("the jump button sent ${pi.controls}", pi.controls.isEmpty())
    }

    @Test
    fun aRowMenuPutsWhatIsPlayingAfterThatRowAndTheDeviceIsToldWhichItemWasPlaying() {
        val pi = show(tv)
        compose.onAllNodesWithContentDescription(text(R.string.queue_menu))[1].performClick()
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.queue_playing_after_this)).performScrollTo().performClick()
        compose.waitUntil(WAIT_MS) { pi.controls.isNotEmpty() }

        val sent = pi.controls.single()
        assertEquals(TargetAction.EDIT, sent.action)
        assertEquals(QueueEdit.CurrentAfter("b"), sent.edit)
        assertEquals("a", sent.playingId)
    }

    @Test
    fun thePlayingRowOffersNoPutWhatIsPlayingAfterThisOne() {
        show(tv)
        compose.onAllNodesWithContentDescription(text(R.string.queue_menu))[0].performClick()
        compose.waitForIdle()

        assertEquals(
            0,
            compose.onAllNodesWithText(text(R.string.queue_playing_after_this)).fetchSemanticsNodes().size,
        )
    }

    @Test
    fun theTargetButtonWorksAgainAfterYouScrollAway() {
        show(longQueue(playingAt = FAR))
        compose.onNodeWithTag(JUMP_TO_PLAYING_TAG).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(QUEUE_LIST_TAG).performScrollToIndex(0)
        compose.waitForIdle()
        compose.onAllNodesWithText("Episode $FAR").assertCountEquals(0)

        compose.onNodeWithTag(JUMP_TO_PLAYING_TAG).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Episode $FAR").assertIsDisplayed()
    }

    @Test
    fun theTargetButtonFollowsTheTargetsNewPlayingItem() {
        val pi = show(longQueue(playingAt = 5))
        pi.targets = listOf(longQueue(playingAt = FAR))
        runBlocking { repo.refresh("test") }
        compose.waitForIdle()

        compose.onNodeWithTag(JUMP_TO_PLAYING_TAG).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Episode $FAR").assertIsDisplayed()
    }

    @Test
    fun aQueueWithNothingPlayingOffersNoTargetButton() {
        show(longQueue(playingAt = -1))
        compose.onAllNodesWithTag(JUMP_TO_PLAYING_TAG).assertCountEquals(0)
    }

    @Test
    fun aTargetWithNoQueueOffersNoTargetButton() {
        show(tv.copy(entries = emptyList(), at = -1, playing = false))
        compose.onAllNodesWithTag(JUMP_TO_PLAYING_TAG).assertCountEquals(0)
    }

    @Test
    fun aDevicesQueueWearsTheSameTitleAsThePhonesEvenBeforeItHasAnswered() {
        val pi = show(tv)
        compose.onNodeWithText(text(R.string.queue_title)).assertIsDisplayed()

        pi.targets = emptyList()
        runBlocking { repo.refresh("test") }
        compose.waitForIdle()

        compose.onNodeWithText(text(R.string.queue_title)).assertIsDisplayed()
    }

    private fun text(id: Int): String = context.getString(id)

    private companion object {
        const val LONG_QUEUE = 80
        const val FAR = 60
        val EARLY_GROUP = 2..9
        const val WAIT_MS = 10_000L
        const val SETTLE_MS = 600L
        const val MAX_CARD_SHARE = 0.5
        const val MIN_SWATCH_DP = 48
    }
}
