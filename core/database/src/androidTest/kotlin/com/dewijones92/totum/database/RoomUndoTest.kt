package com.dewijones92.totum.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

class RoomUndoTest {

    private lateinit var database: TotumDatabase
    private lateinit var playlists: RoomLocalPlaylistStore
    private lateinit var history: RoomPlayHistoryStore

    private fun video(id: String) = PlayableItem(
        item = MediaItem(MediaItemId(id), SourceId("ch"), id, publishedAt = null, duration = null),
        handle = PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
    )

    @Before
    fun createStores() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            TotumDatabase::class.java,
        ).build()
        playlists = RoomLocalPlaylistStore(database.localPlaylistDao())
        history = RoomPlayHistoryStore(database.playHistoryDao(), limit = 3)
    }

    @After
    fun closeDatabase() = database.close()

    @Test
    fun everyPlaylistsMembersAreReadInOrderAndAddingSaysWhatWasNew() = runTest {
        val road = playlists.create("Road")
        val sleep = playlists.create("Sleep")
        assertTrue(playlists.addItem(road, video("b")))
        assertTrue(playlists.addItem(road, video("a")))
        assertFalse(playlists.addItem(road, video("b")))
        val elsewhere = PlayHandle.External(HttpUrl.of("https://www.bbc.co.uk/iplayer/episode/x"))
        playlists.addItem(sleep, video("tv").copy(handle = elsewhere))

        val members = playlists.observeMembers().first()

        assertEquals(listOf("b", "a"), members.getValue(road).map { it.id.value })
        assertTrue(members.getValue(road).all { it.fetchable })
        assertFalse(members.getValue(sleep).single().fetchable)
    }

    @Test
    fun aDeletedPlaylistComesBackWithItsItemsAndItsPlaceInTheList() = runTest {
        val first = playlists.create("First")
        Thread.sleep(CLOCK_TICK_MS)
        val middle = playlists.create("Middle")
        Thread.sleep(CLOCK_TICK_MS)
        val last = playlists.create("Last")
        listOf("a", "b", "c").forEach { playlists.addItem(middle, video(it)) }

        val removed = playlists.delete(middle)!!
        assertEquals(listOf(last, first), playlists.observePlaylists().first().map { it.id })

        playlists.restore(removed)

        assertEquals(listOf(last, middle, first), playlists.observePlaylists().first().map { it.id })
        assertEquals(listOf("a", "b", "c"), playlists.observeItems(middle).first().map { it.item.id.value })
    }

    @Test
    fun deletingAPlaylistThatIsGoneReturnsNothing() = runTest {
        assertNull(playlists.delete(com.dewijones92.totum.domain.PlaylistId("gone")))
    }

    @Test
    fun aClearedHistoryComesBackInOrderBehindWhatWasPlayedMeanwhile() = runTest {
        listOf("a", "b").forEach {
            history.record(video(it))
            Thread.sleep(CLOCK_TICK_MS)
        }
        val cleared = history.clear()
        assertEquals(listOf("b", "a"), cleared.map { it.played.item.id.value })
        assertEquals(emptyList<String>(), history.observe().first().map { it.item.id.value })

        history.record(video("new"))
        history.restore(cleared)

        assertEquals(listOf("new", "b", "a"), history.observe().first().map { it.item.id.value })
    }

    @Test
    fun restoringTheHistoryRespectsTheCap() = runTest {
        listOf("a", "b", "c").forEach {
            history.record(video(it))
            Thread.sleep(CLOCK_TICK_MS)
        }
        val cleared = history.clear()
        history.record(video("x"))
        Thread.sleep(CLOCK_TICK_MS)
        history.record(video("y"))

        history.restore(cleared)

        assertEquals(listOf("y", "x", "c"), history.observe().first().map { it.item.id.value })
    }

    @Test
    fun aPlaysDeviceSurvivesStorageAndAClearUndo() = runTest {
        val tv = PlayedOn("target-tv", "📺 LG TV")
        history.record(video("a"), tv)
        Thread.sleep(CLOCK_TICK_MS)
        history.record(video("b"))
        assertEquals(mapOf("a" to tv), history.observePlayedOn().first())

        history.restore(history.clear())

        assertEquals(listOf("b", "a"), history.observe().first().map { it.item.id.value })
        assertEquals(mapOf("a" to tv), history.observePlayedOn().first())
    }

    @Test
    fun aRowWithNoDeviceShowsNone() = runTest {
        history.record(video("old"))

        assertEquals(emptyMap<String, PlayedOn>(), history.observePlayedOn().first())
    }

    @Test
    fun aLearnedFactFillsEverySavedCopyAndMovesNone() = runTest {
        val tv = PlayedOn("target-tv", "📺 LG TV")
        val road = playlists.create("Road")
        val sleep = playlists.create("Sleep")
        listOf("a", "b", "c").forEach { playlists.addItem(road, video(it)) }
        playlists.addItem(sleep, video("a"))
        history.record(video("a"), tv)
        Thread.sleep(CLOCK_TICK_MS)
        history.record(video("b"))
        val day = Instant.parse("2026-11-23T12:00:00Z")

        val learned = video("a").item.copy(viewsText = "24K views", publishedAt = day)
        playlists.learnFacts(learned)
        history.learnFacts(learned)

        val onTheRoad = playlists.observeItems(road).first()
        assertEquals(listOf("a", "b", "c"), onTheRoad.map { it.item.id.value })
        assertEquals(listOf("24K views", null, null), onTheRoad.map { it.item.viewsText })
        assertEquals(video("a").handle, onTheRoad.first().handle)
        assertEquals("24K views", playlists.observeItems(sleep).first().single().item.viewsText)
        val played = history.observe().first()
        assertEquals(listOf("b", "a"), played.map { it.item.id.value })
        assertEquals(listOf(null, day), played.map { it.item.publishedAt })
        assertEquals(mapOf("a" to tv), history.observePlayedOn().first())
    }

    @Test
    fun aLearnedFactNeverReplacesWhatARowSaidNorBringsBackARemovedOne() = runTest {
        val road = playlists.create("Road")
        playlists.addItem(road, video("a").let { it.copy(item = it.item.copy(viewsText = "1K views")) })

        playlists.learnFacts(video("a").item.copy(viewsText = "9M views"))
        playlists.learnFacts(video("gone").item.copy(viewsText = "2K views"))
        history.learnFacts(video("gone").item.copy(viewsText = "2K views"))

        assertEquals(listOf("1K views"), playlists.observeItems(road).first().map { it.item.viewsText })
        assertTrue(history.observe().first().isEmpty())
    }

    private companion object {
        const val CLOCK_TICK_MS = 5L
    }
}
