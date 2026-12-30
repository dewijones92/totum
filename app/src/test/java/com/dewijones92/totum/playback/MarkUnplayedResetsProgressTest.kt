package com.dewijones92.totum.playback

import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.data.targets.DevicePlacesAsk
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPlaysAnswer
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import com.dewijones92.totum.queue.RandomStarts
import com.dewijones92.totum.targets.DevicePlacesProgressStore
import com.dewijones92.totum.targets.InMemoryTargetColours
import com.dewijones92.totum.targets.OtherPlace
import com.dewijones92.totum.targets.PlaceBook
import com.dewijones92.totum.targets.PlacesFromDevices
import com.dewijones92.totum.targets.TargetsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random
import kotlin.time.Duration.Companion.hours

@OptIn(ExperimentalCoroutinesApi::class)
class MarkUnplayedResetsProgressTest {

    private val hour = 3_600_000L
    private val twentyFiveMinutes = 1_500_000L
    private val itemId = MediaItemId("ep-one")
    private val otherId = MediaItemId("ep-two")

    private fun item(id: MediaItemId = itemId) = MediaItem(
        id = id,
        sourceId = SourceId("feed-one"),
        title = "Sample Episode",
        publishedAt = null,
        duration = 1.hours,
    )

    private fun playable(id: MediaItemId = itemId) = PlayableItem(item(id), PlayHandle.Podcast())

    private fun state(
        id: MediaItemId = itemId,
        positionMs: Long = twentyFiveMinutes,
        isPlaying: Boolean = true,
        wantsToPlay: Boolean = isPlaying,
        hasEnded: Boolean = false,
    ) = PlaybackState(
        itemId = id,
        title = "Sample Episode",
        artist = "Sample Show",
        artworkUrl = null,
        kind = MediaKind.PODCAST,
        isPlaying = isPlaying,
        wantsToPlay = wantsToPlay,
        hasEnded = hasEnded,
        positionMs = positionMs,
        durationMs = hour,
        speed = 1f,
    )

    @Test
    fun `marking a played item unplayed resets saved progress to unplayed`() = runTest {
        val raw = InMemoryPlaybackProgressStore()
        val controller = FakePlaybackController()
        val byHand = HandPlayedProgressStore(raw, controller::resetToStart) {}
        raw.setPlayed(itemId, true)

        byHand.setPlayed(itemId, false)

        assertEquals(PlayState.Unplayed, raw.playState(itemId))
        assertNull(raw.resumePositionMs(itemId))
    }

    @Test
    fun `marking an in-progress item unplayed resets saved progress to unplayed`() = runTest {
        val raw = InMemoryPlaybackProgressStore()
        val controller = FakePlaybackController()
        val byHand = HandPlayedProgressStore(raw, controller::resetToStart) {}
        raw.save(itemId, twentyFiveMinutes, hour)

        byHand.setPlayed(itemId, false)

        assertEquals(PlayState.Unplayed, raw.playState(itemId))
        assertNull(raw.resumePositionMs(itemId))
    }

    @Test
    fun `marking the playing item unplayed takes the player to zero and clears saved progress`() = runTest {
        val raw = InMemoryPlaybackProgressStore()
        val controller = FakePlaybackController()
        val byHand = HandPlayedProgressStore(raw, controller::resetToStart) {}
        raw.save(itemId, twentyFiveMinutes, hour)
        controller.emitState(state(itemId, twentyFiveMinutes, isPlaying = true))

        byHand.setPlayed(itemId, false)

        assertEquals(0L, controller.state.value?.positionMs)
        assertTrue(controller.state.value?.isPlaying == true)
        assertEquals(PlayState.Unplayed, raw.playState(itemId))
        assertNull(raw.resumePositionMs(itemId))
    }

    @Test
    fun `an item lined up to play next at its old place is no longer lined up once marked unplayed`() = runTest {
        val controller = FakePlaybackController()
        val byHand = HandPlayedProgressStore(InMemoryPlaybackProgressStore(), controller::resetToStart) {}
        controller.emitState(state(itemId))
        controller.armNext(item(otherId), MediaKind.PODCAST, skipSegments = emptyList(), subtitles = emptyList())

        byHand.setPlayed(otherId, false)

        assertNull(controller.armedNext)
        assertEquals(twentyFiveMinutes, controller.state.value?.positionMs)
    }

    @Test
    fun `marking the currently paused item unplayed seeks player to zero and keeps it paused`() = runTest {
        val raw = InMemoryPlaybackProgressStore()
        val controller = FakePlaybackController()
        val byHand = HandPlayedProgressStore(raw, controller::resetToStart) {}
        raw.save(itemId, twentyFiveMinutes, hour)
        controller.emitState(state(itemId, twentyFiveMinutes, isPlaying = false, wantsToPlay = false))

        byHand.setPlayed(itemId, false)

        assertEquals(0L, controller.state.value?.positionMs)
        assertFalse(controller.state.value?.isPlaying == true)
        assertFalse(controller.state.value?.wantsToPlay == true)
        assertEquals(PlayState.Unplayed, raw.playState(itemId))
    }

    @Test
    fun `marking an ended loaded item unplayed resets position to zero without auto-restarting`() = runTest {
        val raw = InMemoryPlaybackProgressStore()
        val controller = FakePlaybackController()
        val byHand = HandPlayedProgressStore(raw, controller::resetToStart) {}
        raw.setPlayed(itemId, true)
        controller.emitState(state(itemId, hour, isPlaying = false, wantsToPlay = true, hasEnded = true))

        byHand.setPlayed(itemId, false)

        assertEquals(0L, controller.state.value?.positionMs)
        assertFalse(controller.state.value?.hasEnded == true)
        assertFalse(controller.state.value?.wantsToPlay == true)
        assertEquals(PlayState.Unplayed, raw.playState(itemId))
    }

    @Test
    fun `marking a different item unplayed leaves the active player position alone`() = runTest {
        val raw = InMemoryPlaybackProgressStore()
        val controller = FakePlaybackController()
        val byHand = HandPlayedProgressStore(raw, controller::resetToStart) {}
        raw.save(otherId, twentyFiveMinutes, hour)
        controller.emitState(state(itemId, twentyFiveMinutes, isPlaying = true))

        byHand.setPlayed(otherId, false)

        assertEquals(twentyFiveMinutes, controller.state.value?.positionMs)
        assertEquals(PlayState.Unplayed, raw.playState(otherId))
    }

    @Test
    fun `marking an item unplayed clears any pending random start so next play starts at zero`() = runTest {
        val raw = InMemoryPlaybackProgressStore()
        val randomStarts = RandomStarts(raw, file = null, scope = backgroundScope, random = Random(42))
        val byHand = HandPlayedProgressStore(randomStarts, {}) {}
        randomStarts.assign(listOf(item()), "shuffle test", atRandom = true)
        assertTrue((randomStarts.peek(itemId) ?: 0L) > 0L)

        byHand.setPlayed(itemId, false)

        assertNull(randomStarts.peek(itemId))
        assertNull(randomStarts.resumePositionMs(itemId))
    }

    private val speaker = Target("bar", "Speaker", TargetKind.SPEAKER)
    private val tv = Target("tv-one", "Living TV", TargetKind.TV)
    private val controls = mutableListOf<Pair<String, TargetControl>>()

    private fun holding(target: Target, ids: List<MediaItemId>, startsAt: Map<String, Long> = emptyMap()) = TargetState(
        target,
        entries = ids.map { TargetEntry(playable(it).toBackup()) },
        at = 0,
        playing = true,
        positionMs = twentyFiveMinutes,
        startsAt = startsAt,
    )

    private fun pi(vararg states: TargetState) = object : TargetsApi {
        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(states.toList()))

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
            controls += id to control
            return HomeAnswer.Ok(states.first { it.target.id == id })
        }

        override suspend fun plays(after: Long?): HomeAnswer<TargetPlaysAnswer> =
            HomeAnswer.Ok(TargetPlaysAnswer("plays", 0))

        override suspend fun playsAndPlaces(
            after: Long?,
            places: DevicePlacesAsk?,
        ): HomeAnswer<TargetPlaysAnswer> = HomeAnswer.Ok(
            TargetPlaysAnswer("plays", 0, places = DevicePlacesAnswer("e", 0, 1_000L, emptyList<DevicePlace>())),
        )
    }

    private suspend fun TestScope.targetsWith(pi: TargetsApi) = TargetsRepository(
        pi,
        { Requester("me", "My phone") },
        InMemoryTargetColours(),
        backgroundScope,
        working = UnconfinedTestDispatcher(testScheduler),
    ).also { it.refresh("test") }

    @Test
    fun `marking an item unplayed seeks a Pi target currently holding it back to zero`() = runTest {
        val repo = targetsWith(pi(holding(speaker, listOf(itemId)), holding(tv, listOf(otherId))))
        val raw = InMemoryPlaybackProgressStore()
        val byHand = HandPlayedProgressStore(raw, {}, repo::resetToStart)
        raw.save(itemId, twentyFiveMinutes, hour)

        byHand.setPlayed(itemId, false)
        runCurrent()

        assertEquals(
            listOf("bar" to TargetControl(TargetAction.SEEK, positionMs = 0L, itemId = itemId.value)),
            controls,
        )
        assertEquals(PlayState.Unplayed, raw.playState(itemId))
    }

    @Test
    fun `an item waiting in a Pi target's queue loses its start place and nothing else moves`() = runTest {
        val waiting = holding(tv, listOf(itemId, otherId), startsAt = mapOf(otherId.value to 900_000L))
        val repo = targetsWith(pi(waiting))
        val byHand = HandPlayedProgressStore(InMemoryPlaybackProgressStore(), {}, repo::resetToStart)

        byHand.setPlayed(otherId, false)
        runCurrent()

        assertEquals(
            listOf("tv-one" to TargetControl(TargetAction.SEEK, itemIds = listOf(otherId.value))),
            controls,
        )
    }

    @Test
    fun `marking an item unplayed clears a waiting device place so it cannot resume or carry on there`() = runTest {
        var now = 2_000_000L
        val raw = InMemoryPlaybackProgressStore { now }
        var book = PlaceBook(
            others = mapOf(
                itemId.value to OtherPlace(
                    positionMs = twentyFiveMinutes,
                    durationMs = hour,
                    device = "Speaker",
                    atMs = now - 10_000L,
                    waits = true,
                ),
            ),
        )
        val places = PlacesFromDevices(raw, { null }, load = { book }, keep = { book = it }, clock = { now })
        val store = DevicePlacesProgressStore(raw) { places }
        raw.save(itemId, 60_000L, hour)

        store.setPlayed(itemId, false)

        assertNull(places.others.value[itemId.value])
        assertNull(places.whereADeviceStarts(itemId.value))
        assertNull(places.furtherThan(itemId.value, 0L, 10_000L))
        assertEquals(PlayState.Unplayed, raw.playState(itemId))
    }
}
