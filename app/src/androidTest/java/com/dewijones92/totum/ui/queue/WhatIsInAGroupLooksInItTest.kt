package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.down
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.targets.Requester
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
import com.dewijones92.totum.targets.ContextTargetWords
import com.dewijones92.totum.targets.InMemoryTargetColours
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.mainThreadScope
import com.dewijones92.totum.ui.player.UpNextSection
import com.dewijones92.totum.ui.scrollListTo
import com.dewijones92.totum.ui.scrollListToText
import com.dewijones92.totum.ui.typeInListFilter
import com.dewijones92.totum.ui.upNextControls
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WhatIsInAGroupLooksInItTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = mainThreadScope()
    private val container = FakeAppContainer()
    private val radio = QueueGroup("radio:test", "Radio · Quiet mornings")
    private val album = QueueGroup("album:test", "Songs for a test")

    @After
    fun stop() = scope.cancel()

    private fun playable(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("s"),
            title = "Song $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun queued() {
        val queue = container.playbackQueue
        queue.playAll(listOf("r1", "r2", "r3").map(::playable), radio)
        queue.enqueueAll(listOf("a1", "a2", "a3").map(::playable), album)
        queue.enqueueAll(listOf("mine1", "mine2").map(::playable))
        compose.waitUntil(WAIT_MS) { queue.state.value.current?.item?.item?.id?.value == "r1" }
    }

    private fun shown(dark: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent {
            TotumTheme(darkTheme = dark) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    ProvidePlayStates(container, onOpenSource = {}) {
                        Surface(Modifier.fillMaxSize()) { content() }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun showQueue(dark: Boolean = false, fontScale: Float = 1f) {
        queued()
        shown(dark, fontScale) { QueueScreen(container) }
    }

    private fun fold(group: QueueGroup) {
        val header = hasTestTag(queueGroupHeaderTag(group.id))
        compose.scrollListTo(header, hasTestTag(QUEUE_LIST_TAG))
        compose.onNodeWithTag(queueGroupHeaderTag(group.id)).performClick()
        compose.waitForIdle()
        compose.scrollListTo(header, hasTestTag(QUEUE_LIST_TAG))
    }

    private fun scrollToSong(id: String) = compose.scrollListToText("Song $id", hasTestTag(QUEUE_LIST_TAG))

    private fun assertSaysItsGroup(id: String, group: QueueGroup) {
        compose.onNodeWithText("Song $id")
            .assert(hasStateDescription(context.getString(R.string.queue_row_in_group_spoken, group.title)))
    }

    private fun assertTheSongTouchesItsHeader() {
        val header = compose.onNodeWithTag(queueGroupHeaderTag(radio.id)).fetchSemanticsNode().boundsInRoot
        val label = compose.onNodeWithText(context.getString(R.string.queue_now_playing_from_group))
        val gap = (label.fetchSemanticsNode().boundsInRoot.top - header.bottom) / compose.density.density
        assertTrue("the playing song starts ${gap}dp under its group's header", gap in 0f..LABEL_GAP_DP)
    }

    @Test
    fun aFoldedGroupHoldsThePlayingSongAndCountsOnlyWhatIsHidden() {
        showQueue()
        fold(radio)

        compose.onNodeWithText(context.getString(R.string.queue_now_playing_from_group)).assertExists()
        compose.onNodeWithText(hiddenWords(2), useUnmergedTree = true).assertExists()
        assertTheSongTouchesItsHeader()
        assertSaysItsGroup("r1", radio)
        TestShots.take("queue-group-folded-playing")
    }

    @Test
    fun anOpenGroupTheNextGroupAndYourOwnSongsAreToldApart() {
        showQueue()
        TestShots.take("queue-group-open-playing")

        scrollToSong("r3")
        assertSaysItsGroup("r3", radio)
        TestShots.take("queue-groups-side-by-side")

        scrollToSong("a3")
        assertSaysItsGroup("a3", album)
        TestShots.take("queue-ungrouped-after-group")
    }

    @Test
    fun twoFoldedGroupsAndYourOwnSongsInTheDark() {
        showQueue(dark = true)
        fold(album)
        fold(radio)

        compose.onNodeWithText(hiddenWords(2), useUnmergedTree = true).assertExists()
        compose.onNodeWithText(hiddenWords(3), useUnmergedTree = true).assertExists()
        TestShots.take("queue-group-folded-dark")

        fold(radio)
        TestShots.take("queue-group-open-dark")
    }

    @Test
    fun largeTextWrapsInsideThePanel() {
        showQueue(fontScale = LARGE)
        fold(radio)

        compose.onNodeWithTag(queueGroupHeaderTag(radio.id)).assertIsDisplayed()
        TestShots.take("queue-group-folded-large-text")
    }

    @Test
    fun aFilteredRowSaysItsGroupItself() {
        showQueue()
        compose.typeInListFilter("a1") { compose.waitForIdle() }

        compose.onNodeWithText("Song a1").assert(hasText(inGroup(album), substring = true))
        TestShots.take("queue-group-filtered")
    }

    @Test
    fun selectingRowsKeepsThePanelAndTheTickedRowsStandOut() {
        showQueue()
        scrollToSong("r1")
        compose.onNodeWithText("Song r1").performTouchInput { longClick() }
        compose.waitForIdle()

        TestShots.take("queue-group-selecting")
    }

    @Test
    fun aLiftedRowLeavesThePanel() {
        showQueue()
        scrollToSong("r2")
        val grip = { compose.onNodeWithTag(queueRowGripTag("r2"), useUnmergedTree = true) }
        grip().performTouchInput { down(center) }
        repeat(DRAG_STEPS) { grip().performTouchInput { moveBy(Offset(0f, DRAG_STEP_DP * density)) } }
        TestShots.take("queue-group-row-lifted")
        grip().performTouchInput { up() }
        compose.waitForIdle()

        assertSaysItsGroup("r2", radio)
    }

    @Test
    fun aDevicesQueueDrawsItsGroupsTheSameWay() {
        val deck = TargetState(
            Target("tv", "Test TV", TargetKind.TV),
            entries = listOf(entry("r1", radio), entry("r2", radio), entry("a1", album), entry("mine1")),
            at = 0,
            playing = true,
            positionMs = 60_000,
            durationMs = 200_000,
        )
        val targets = TargetsRepository(
            Pi(deck),
            { Requester("me", "My phone") },
            InMemoryTargetColours(),
            scope,
            words = ContextTargetWords(context),
        )
        shown { RemoteQueue(targets, "tv") }
        runBlocking { targets.refresh("test") }
        compose.waitUntil(WAIT_MS) { targets.targets.value.isNotEmpty() }
        compose.waitForIdle()

        compose.scrollListToText("Song r2", hasTestTag(REMOTE_LIST_TAG))
        assertSaysItsGroup("r2", radio)
        TestShots.take("queue-group-device")
    }

    @Test
    fun upNextInThePlayerDrawsItsGroupsTheSameWay() {
        queued()
        shown {
            val queue by container.playbackQueue.state.collectAsState()
            Box(Modifier.padding(16.dp)) {
                UpNextSection(upNextControls(container.playbackQueue, queue.upNext))
            }
        }

        assertSaysItsGroup("r2", radio)
        compose.onNodeWithText(album.title).assertExists()
        TestShots.take("queue-group-up-next")
    }

    private fun hiddenWords(count: Int) =
        context.resources.getQuantityString(R.plurals.queue_group_hidden, count, count)

    private fun inGroup(group: QueueGroup) = context.getString(R.string.queue_row_in_group, group.title)

    private fun entry(id: String, group: QueueGroup? = null) = TargetEntry(
        BackupItem(
            id,
            "feed",
            "Song $id",
            mediaUrl = "https://x.test/$id.mp3",
            contentKind = "STANDARD",
            playbackType = "AUDIO",
        ),
        groupId = group?.id,
        groupTitle = group?.title,
    )

    private class Pi(private val deck: TargetState) : TargetsApi {
        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(listOf(deck)))
        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val LABEL_GAP_DP = 16f
        const val LARGE = 1.8f
        const val DRAG_STEPS = 6
        const val DRAG_STEP_DP = 8f
    }
}
