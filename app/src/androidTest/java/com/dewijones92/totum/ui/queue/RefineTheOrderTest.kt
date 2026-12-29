package com.dewijones92.totum.ui.queue

import android.content.Intent
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.down
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.SharedLink
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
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
import com.dewijones92.totum.innertube.music.MusicAlbum
import com.dewijones92.totum.innertube.music.MusicReleaseKind
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PHONE_QUEUE
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.ask.ASK_SCREEN_TAG
import com.dewijones92.totum.ui.ask.AskRequests
import com.dewijones92.totum.ui.pickInMore
import com.dewijones92.totum.ui.player.FULL_PLAYER_TAG
import com.dewijones92.totum.ui.scrollListToText
import com.dewijones92.totum.ui.search.SearchRequests
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** ADR 233: the numbered rows on a page of their own, and numbers that are still there after a look at another tab. */
class RefineTheOrderTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var container: FakeAppContainer
    private var pxPerDp = 1f
    private val openPlayer = mutableIntStateOf(0)
    private val picks get() = container.orderPicks.on(PHONE_QUEUE)

    @After
    fun forgetWhatWasAskedFor() {
        SearchRequests.consumed()
        AskRequests.consumed()
    }

    private fun playable(id: String, title: String = "Item $id") = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("s"),
            title = title,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.test/$id.mp3"),
            author = "A made-up maker",
        ),
        handle = PlayHandle.Podcast(),
    )

    private fun aPhoneWith(rows: List<PlayableItem>, phone: FakeAppContainer = FakeAppContainer()) = phone.also {
        it.playbackQueue.playAll(listOf(playable("now")))
        it.playbackQueue.enqueueAll(rows)
    }

    private fun theQueueTab(
        of: FakeAppContainer = aPhoneWith(LETTERS.map { playable(it) }),
        wide: Int = WIDE,
        tall: Int = TALL,
        letters: Float = 1f,
    ) {
        container = of
        compose.setContent {
            OnAScreen(wide, tall, letters) {
                TotumTheme {
                    AppShell(container, askForNotifications = {}, openPlayerRequest = openPlayer.intValue)
                }
            }
        }
        tab(R.string.destination_queue)
    }

    @Composable
    private fun OnAScreen(wide: Int, tall: Int, letters: Float, content: @Composable () -> Unit) {
        DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(wide.dp, tall.dp))) {
            pxPerDp = LocalDensity.current.density
            val bar = (BAR_DP * pxPerDp).toInt()
            val edges = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, bar, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, bar))
                .build()
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(edges)) {
                CompositionLocalProvider(LocalDensity provides Density(pxPerDp, letters), content)
            }
        }
    }

    private fun tab(label: Int) {
        compose.onNode(hasText(context.getString(label)) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun touch(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun number(vararg ids: String) {
        compose.pickInMore(PUT_IN_ORDER_TAG)
        ids.forEach { id ->
            compose.scrollListToText("Item $id", hasTestTag(QUEUE_LIST_TAG))
            compose.onNodeWithText("Item $id").performClick()
        }
        compose.waitForIdle()
    }

    private fun numbered(rows: List<PlayableItem>) = compose.runOnIdle {
        picks.begin(rows.map { it.item.id.value }, "the test")
    }

    private fun act(id: String, label: Int) {
        val said = context.getString(label)
        val action = compose.onNodeWithTag(refineRowTag(id)).fetchSemanticsNode()
            .config.getOrNull(SemanticsActions.CustomActions).orEmpty().single { it.label == said }
        compose.runOnIdle { assertTrue(action.action()) }
        compose.waitForIdle()
    }

    private fun queued() = container.playbackQueue.state.value.entries.map { it.item.item.id.value }

    private fun barIsGone() = compose.onNodeWithTag(PUT_IN_ORDER_BAR_TAG).assertDoesNotExist()

    private fun refineIsGone() = compose.onNodeWithTag(REFINE_ORDER_TAG).assertDoesNotExist()

    private fun boundsOf(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun drag(tag: String, byPx: Float) {
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(tag, useUnmergedTree = true).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(FRAME_MS)
        repeat(STEPS) {
            compose.onNodeWithTag(REFINE_ORDER_TAG).performTouchInput { moveBy(Offset(0f, byPx / STEPS)) }
            compose.mainClock.advanceTimeBy(FRAME_MS * 2)
        }
        compose.onNodeWithTag(REFINE_ORDER_TAG).performTouchInput { up() }
        compose.mainClock.advanceTimeBy(FRAME_MS * SETTLE_FRAMES)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun theLastOfFiveDraggedToTheFrontPlaysNextAfterDone() {
        theQueueTab()
        number("a", "b", "c", "d", "e")
        touch(PUT_IN_ORDER_REFINE_TAG)
        val row = boundsOf(refineRowTag("d")).top - boundsOf(refineRowTag("c")).top

        drag(refineGripTag("e"), byPx = -row * ROWS_AND_A_BIT)

        assertEquals(listOf("e", "a", "b", "c", "d"), picks.ids)
        assertEquals("nothing moves in the queue before Done", listOf("now") + LETTERS, queued())
        touch(REFINE_ORDER_DONE_TAG)
        assertEquals(listOf("now", "e", "a", "b", "c", "d", "f"), queued())
        refineIsGone()
        barIsGone()
    }

    @Test
    fun aRowThatIsHeldCanBeDraggedToo() {
        theQueueTab()
        number("a", "b", "c")
        touch(PUT_IN_ORDER_REFINE_TAG)
        val row = boundsOf(refineRowTag("b")).top - boundsOf(refineRowTag("a")).top
        compose.mainClock.autoAdvance = false

        compose.onNodeWithTag(refineRowTag("a")).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(HELD_MS)
        repeat(STEPS) {
            compose.onNodeWithTag(REFINE_ORDER_TAG).performTouchInput { moveBy(Offset(0f, row * 3.2f / STEPS)) }
            compose.mainClock.advanceTimeBy(FRAME_MS * 2)
        }
        compose.onNodeWithTag(REFINE_ORDER_TAG).performTouchInput { up() }
        compose.mainClock.advanceTimeBy(FRAME_MS * SETTLE_FRAMES)
        compose.mainClock.autoAdvance = true

        assertEquals(listOf("b", "c", "a"), compose.runOnIdle { picks.ids })
        touch(REFINE_ORDER_DONE_TAG)
        assertEquals(listOf("now", "b", "c", "a", "d", "e", "f"), queued())
    }

    @Test
    fun backAndTheArrowKeepTheNewOrderAndTheNumbers() {
        theQueueTab()
        number("a", "b", "c")
        touch(PUT_IN_ORDER_REFINE_TAG)
        act("c", R.string.queue_refine_to_top)

        back()

        refineIsGone()
        compose.onNodeWithTag(PUT_IN_ORDER_BAR_TAG).assertIsDisplayed()
        assertEquals(listOf("c", "a", "b"), picks.ids)

        touch(PUT_IN_ORDER_REFINE_TAG)
        act("c", R.string.queue_refine_to_end)
        act("b", R.string.pin_move_up)
        compose.onNode(hasContentDescription(context.getString(R.string.back)) and hasClickAction()).performClick()
        compose.waitForIdle()

        refineIsGone()
        assertEquals(listOf("b", "a", "c"), picks.ids)
        touch(PUT_IN_ORDER_DONE_TAG)
        assertEquals(listOf("now", "b", "a", "c", "d", "e", "f"), queued())
    }

    @Test
    fun touchingANumberOffersTheOthersAndTheCrossTakesItAway() {
        theQueueTab()
        number("a", "b", "c", "d")
        touch(PUT_IN_ORDER_REFINE_TAG)

        touch(refineNumberTag("d"))
        compose.onNodeWithTag(ORDER_NUMBER_CHOICE_TAG).assertIsDisplayed()
        touch(orderNumberChoiceTag(1))
        assertEquals(listOf("d", "a", "b", "c"), picks.ids)
        assertEquals(
            context.getString(R.string.queue_refine_number_spoken, 1),
            compose.onNodeWithTag(refineRowTag("d")).fetchSemanticsNode()
                .config.getOrNull(SemanticsProperties.StateDescription),
        )

        touch(refineTakeAwayTag("a"))
        act("b", R.string.queue_refine_take_away)
        assertEquals(listOf("d", "c"), picks.ids)
        compose.onNodeWithTag(REFINE_ORDER_HINT_TAG).assertTextEquals(context.getString(R.string.queue_refine_hint))

        touch(refineTakeAwayTag("d"))
        compose.onNodeWithTag(REFINE_ORDER_HINT_TAG).assertTextEquals(context.getString(R.string.queue_refine_too_few))
        touch(refineTakeAwayTag("c"))
        compose.onNodeWithTag(REFINE_ORDER_DONE_TAG).assertIsNotEnabled()
        back()
        compose.onNodeWithTag(PUT_IN_ORDER_REFINE_TAG).assertIsNotEnabled()
    }

    @Test
    fun aRowThatLeavesTheQueueMeanwhileLeavesThePageAndAnEmptyQueueClosesIt() {
        theQueueTab()
        number("a", "b", "c")
        touch(PUT_IN_ORDER_REFINE_TAG)

        val leaving = container.playbackQueue.state.value.entries.single { it.item.item.id.value == "b" }
        compose.runOnIdle { container.playbackQueue.remove(leaving) }
        compose.waitForIdle()
        compose.onNodeWithTag(refineRowTag("b")).assertDoesNotExist()
        assertEquals(listOf("a", "c"), picks.ids)

        compose.runOnIdle { container.playbackQueue.clear() }
        compose.waitForIdle()
        refineIsGone()
        assertFalse(picks.active)
    }

    @Test
    fun theNumbersAreStillThereAfterAnotherTabAndASearch() {
        theQueueTab()
        number("d", "b", "c")

        tab(R.string.destination_library)
        tab(R.string.destination_queue)
        assertEquals(listOf("d", "b", "c"), picks.ids)
        compose.scrollListToText("Item d", hasTestTag(QUEUE_LIST_TAG))
        compose.onNodeWithTag(orderBadgeTag(1), useUnmergedTree = true).assertExists()

        compose.runOnUiThread { SearchRequests.request("a made-up name", via = "test") }
        compose.waitForIdle()
        back()
        assertEquals("Back left the search and not the numbering", listOf("d", "b", "c"), picks.ids)

        touch(PUT_IN_ORDER_DONE_TAG)
        assertEquals(listOf("now", "d", "b", "c", "a", "e", "f"), queued())
    }

    @Test
    fun backWithTheQueueInFrontStillCancels() {
        theQueueTab()
        number("d", "b")

        back()

        barIsGone()
        assertFalse(picks.active)
        assertEquals(listOf("now") + LETTERS, queued())
    }

    private fun floating(on: Boolean) {
        val activity = compose.activity
        compose.runOnUiThread { activity.onPictureInPictureModeChanged(on, activity.resources.configuration) }
        compose.waitForIdle()
    }

    @Test
    fun backAfterTheFloatingWindowClosesThePlayerAndNotTheNumbering() {
        theQueueTab()
        number("d", "b", "c")
        compose.runOnIdle { (container.playbackController as FakePlaybackController).emitState(PLAYING) }
        compose.runOnIdle { openPlayer.intValue++ }
        compose.waitForIdle()
        compose.onNodeWithTag(FULL_PLAYER_TAG).assertIsDisplayed()

        floating(true)
        barIsGone()
        floating(false)
        compose.onNodeWithTag(FULL_PLAYER_TAG).assertIsDisplayed()
        back()

        assertEquals("Back ended the numbering under the player", listOf("d", "b", "c"), picks.ids)
        compose.onNodeWithTag(FULL_PLAYER_TAG).assertDoesNotExist()
        compose.onNodeWithTag(PUT_IN_ORDER_BAR_TAG).assertIsDisplayed()

        back()
        barIsGone()
    }

    @Test
    fun aSharedAlbumAndAskAreSeenAndNotHiddenUnderRefine() {
        val catalogue = FakeYouTubeMusicCatalogue(albumsById = mapOf(ALBUM.browseId to ALBUM))
        theQueueTab(aPhoneWith(LETTERS.map { playable(it) }, FakeAppContainer(musicCatalogue = catalogue)))
        number("a", "b", "c")
        touch(PUT_IN_ORDER_REFINE_TAG)
        act("c", R.string.queue_refine_to_top)

        compose.runOnUiThread {
            container.sharedPages.openAlbum(SharedLink.Album(ALBUM.playlistId.orEmpty()), unnamed = "Album")
        }
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText(ALBUM.title)).fetchSemanticsNodes().isNotEmpty() }
        refineIsGone()
        back()
        compose.onNode(hasText(ALBUM.title)).assertDoesNotExist()
        assertEquals(listOf("c", "a", "b"), picks.ids)

        touch(PUT_IN_ORDER_REFINE_TAG)
        compose.runOnUiThread { AskRequests.handle(Intent(AskRequests.ACTION_ASK), via = "test") }
        compose.waitForIdle()
        compose.onNodeWithTag(ASK_SCREEN_TAG).assertIsDisplayed()
        refineIsGone()
        back()
        compose.onNodeWithTag(ASK_SCREEN_TAG).assertDoesNotExist()
        compose.onNodeWithTag(PUT_IN_ORDER_BAR_TAG).assertIsDisplayed()
        assertEquals(listOf("c", "a", "b"), picks.ids)
    }

    private class Pi(private val deck: TargetState) : TargetsApi {
        val controls = mutableListOf<TargetControl>()
        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(listOf(deck), queueEdits = QueueEdit.VERSION))
        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
            controls += control
            return HomeAnswer.Ok(deck)
        }
    }

    @Test
    fun aDevicesQueueIsRefinedTheSameWay() {
        val entries = listOf("now", "a", "b", "c").map { id ->
            TargetEntry(
                BackupItem(
                    id,
                    "feed",
                    "Item $id",
                    mediaUrl = "https://x.test/$id.mp3",
                    contentKind = "STANDARD",
                    playbackType = "AUDIO",
                ),
            )
        }
        val pi = Pi(TargetState(Target("speaker", "Test speaker", TargetKind.SPEAKER), entries = entries, at = 0))
        theQueueTab(FakeAppContainer(targetsApi = pi))
        compose.waitUntil(WAIT_MS) { container.targets.options.value.size > 1 }
        compose.runOnIdle { container.targets.select("speaker") }
        compose.waitForIdle()
        number("a", "b", "c")
        touch(PUT_IN_ORDER_REFINE_TAG)

        val row = boundsOf(refineRowTag("b")).top - boundsOf(refineRowTag("a")).top
        drag(refineGripTag("c"), byPx = -row * TWO_ROWS_AND_A_BIT)
        touch(REFINE_ORDER_DONE_TAG)
        compose.waitUntil(WAIT_MS) { pi.controls.isNotEmpty() }

        assertEquals(QueueEdit.InOrder(listOf("c", "a", "b")), pi.controls.single().edit)
        refineIsGone()
    }

    private val longTitles = (1..LONG_TITLES).map { n ->
        val title = when (n % 3) {
            0 -> "Part $n: a short one"
            1 -> "Part $n – A made-up programme with a title that is long enough for a second line"
            else -> "Part $n – How to mend an old bicycle with your own hands"
        }
        playable("t$n", title)
    }

    private fun picturesOf(name: String, wide: Int, tall: Int, letters: Float = 1f) {
        theQueueTab(aPhoneWith(longTitles), wide, tall, letters)
        numbered(longTitles.take(NUMBERED))
        compose.waitForIdle()
        TestShots.take("refine-bar-$name")
        listOf(PUT_IN_ORDER_DONE_TAG, PUT_IN_ORDER_REFINE_TAG, PUT_IN_ORDER_CLEAR_TAG, PUT_IN_ORDER_CANCEL_TAG)
            .forEach { button ->
                val high = compose.onNodeWithTag(button).assertIsDisplayed().fetchSemanticsNode().size.height / pxPerDp
                assertTrue("$button is only $high dp high", high >= A_WHOLE_BUTTON)
            }
        assertTrue("no room for a row", boundsOf(QUEUE_LIST_TAG).height / pxPerDp >= PART_OF_A_ROW)
        touch(PUT_IN_ORDER_REFINE_TAG)
        compose.onNodeWithTag(refineRowTag("t1")).assertIsDisplayed()
        TestShots.take("refine-$name")
    }

    @Test
    fun aboutTenRowsFitOnAnOrdinaryPhone() {
        picturesOf("360x800", WIDE, TALL)

        val list = boundsOf(REFINE_ORDER_LIST_TAG)
        val whole = longTitles.take(NUMBERED).count { row ->
            val rowNodes = compose.onAllNodes(hasTestTag(refineRowTag(row.item.id.value))).fetchSemanticsNodes()
            val node = rowNodes.firstOrNull()
            node != null && node.positionInRoot.y + node.size.height <= list.bottom
        }
        Log.i("dewidebug", "refine: $whole whole rows on ${WIDE}x$TALL")
        assertTrue("$whole whole rows", whole >= ABOUT_TEN)
    }

    @Test
    fun itFitsASmallPhone() {
        picturesOf("360x640", WIDE, SMALL)

        compose.onNodeWithTag(refineArtTag("t1"), useUnmergedTree = true).assertExists()
    }

    @Test
    fun itFitsAPhoneOnItsSide() = picturesOf("640x360", SMALL, WIDE)

    @Test
    fun itFitsTheLargestLettersAndTheTitleHasTheWidthOfThePicture() {
        picturesOf("largest-letters", WIDE, SMALL, letters = 2f)

        compose.onNodeWithTag(refineArtTag("t1"), useUnmergedTree = true).assertDoesNotExist()
        val title = compose.onNode(
            hasText(longTitles.first().item.title) and hasAnyAncestor(hasTestTag(refineRowTag("t1"))),
            useUnmergedTree = true,
        )
        val wide = title.fetchSemanticsNode().size.width / pxPerDp
        assertTrue("the title has only $wide dp", wide >= ROOM_FOR_A_TITLE)
    }

    @Test
    fun aMessageLiesOverItAtTheBottom() {
        theQueueTab(aPhoneWith(longTitles), WIDE, SMALL)
        numbered(longTitles.take(NUMBERED))
        compose.waitForIdle()
        touch(PUT_IN_ORDER_REFINE_TAG)

        compose.runOnIdle { container.teller.failed("❌ A made-up download did not finish", "test") }
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodes(hasText("A made-up download", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }

        TestShots.take("refine-with-a-message")
        compose.onNodeWithTag(REFINE_ORDER_DONE_TAG).assertIsDisplayed()
    }

    private companion object {
        val LETTERS = listOf("a", "b", "c", "d", "e", "f")
        val PLAYING = PlaybackState(
            itemId = MediaItemId("now"),
            title = "Item now",
            artist = "A made-up maker",
            artworkUrl = null,
            isPlaying = true,
            positionMs = 1_000,
            durationMs = 600_000,
            speed = 1f,
        )
        val ALBUM = MusicAlbum(
            browseId = "MPREb_made_up",
            title = "A made-up album",
            artist = "A made-up maker",
            artistBrowseId = null,
            year = null,
            kind = MusicReleaseKind.ALBUM,
            summary = null,
            description = null,
            thumbnailUrl = null,
            playlistId = "OLAK5uy_made_up",
            tracks = listOf(MusicSong("s", "A made-up song", null, null, 180, null, HttpUrl.of("https://x.test/s"))),
        )
        const val WIDE = 360
        const val TALL = 800
        const val SMALL = 640
        const val BAR_DP = 24
        const val LONG_TITLES = 16
        const val NUMBERED = 14
        const val ABOUT_TEN = 10
        const val A_WHOLE_BUTTON = 39f
        const val PART_OF_A_ROW = 48f
        const val FRAME_MS = 16L
        const val STEPS = 20
        const val SETTLE_FRAMES = 30L
        const val HELD_MS = 700L
        const val ROWS_AND_A_BIT = 5.2f
        const val TWO_ROWS_AND_A_BIT = 2.2f
        const val ROOM_FOR_A_TITLE = 160f
        const val WAIT_MS = 10_000L
    }
}
