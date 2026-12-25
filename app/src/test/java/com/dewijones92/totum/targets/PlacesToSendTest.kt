package com.dewijones92.totum.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.targets.Begun
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PlacesToSendTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private var now = 1_700_000_000_000L
    private val rows = RowsInMemory { now }
    private val places = PlacesFromDevices(rows, { "waiting" }, { null }, clock = { now })
    private val randomStarts = mutableSetOf<String>()
    private var shown = emptyMap<MediaItemId, PlayState>()
    private val toSend = PlacesToSend(places, { it.value in randomStarts }) { shown }

    private fun item(
        id: String,
        kind: MediaContentKind = MediaContentKind.STANDARD,
        handle: PlayHandle = PlayHandle.Podcast(),
    ) = PlayableItem(
        MediaItem(MediaItemId(id), SourceId("s"), id, publishedAt = null, duration = null, contentKind = kind),
        handle,
    )

    private fun halfHeard(vararg ids: String) =
        ids.associate { MediaItemId(it) to PlayState.InProgress(12 * minute, hour) }

    @Test
    fun `each half-heard podcast, audiobook and video goes with its place, music and live items never`() = runTest {
        shown = halfHeard("podcast", "book", "video", "song", "live")
        val video = PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))

        val sent = toSend.of(
            listOf(
                item("podcast"),
                item("book", MediaContentKind.AUDIOBOOK),
                item("video", handle = video),
                item("song", MediaContentKind.MUSIC),
                item("live", MediaContentKind.LIVE),
            ),
            starting = null,
        )

        assertEquals(listOf("podcast", "book", "video").associateWith { 12 * minute }, sent)
    }

    @Test
    fun `not played, finished, nearly finished and hardly begun items begin at their start`() = runTest {
        shown = mapOf(
            MediaItemId("done") to PlayState.Played,
            MediaItemId("nearly") to PlayState.InProgress(hour - 1_000, hour),
            MediaItemId("hardly") to PlayState.InProgress(3_000, hour),
        )

        assertEquals(emptyMap<String, Long>(), toSend.of(listOf("new", "done", "nearly", "hardly").map(::item), null))
    }

    @Test
    fun `finished since it was last sent goes with 0, sent as finished before goes with nothing`() = runTest {
        places.sent(
            mapOf(
                "unplayed then" to NotedPlace(),
                "half heard then" to NotedPlace(12 * minute, hour),
                "nearly" to NotedPlace(12 * minute, hour),
                "finished then" to NotedPlace(played = true),
                "nearly then" to NotedPlace(hour - 1_000, hour),
            ),
        )
        val ids = places.book.sentWith.keys.toList()
        ids.forEach { rows.put(it, PlayState.Played) }
        rows.put("nearly", PlayState.InProgress(hour - 1_000, hour))
        val over = listOf("unplayed then", "half heard then", "nearly").associateWith { 0L }

        assertEquals(over, toSend.of(ids.map(::item), null))
        val startingWithIt = StartingAt(MediaItemId("half heard then"), null)
        assertEquals("the one it starts with too", over, toSend.of(ids.map(::item), startingWithIt))
    }

    @Test
    fun `finished on the YouTube account only never goes with 0, however often it is sent`() = runTest {
        rows.put("half heard here", PlayState.InProgress(12 * minute, hour))
        val ids = listOf("not here", "half heard here")
        shown = ids.associate { MediaItemId(it) to PlayState.Played }

        repeat(2) { send ->
            assertEquals("send $send", emptyMap<String, Long>(), toSend.of(ids.map(::item), null))
            places.sent(places.asTheyStand(ids) { Begun.LATER })
        }
    }

    @Test
    fun `marked as not played goes with 0 until a send is answered, and a new place wins`() = runTest {
        rows.put("a", PlayState.InProgress(12 * minute, hour))
        places.sent(places.asTheyStand(listOf("a")) { Begun.TOLD })
        rows.setPlayed(MediaItemId("a"), played = false)
        places.reset("a")
        assertEquals(mapOf("a" to 0L), toSend.of(listOf(item("a")), null))

        shown = halfHeard("a")
        assertEquals(mapOf("a" to 12 * minute), toSend.of(listOf(item("a")), null))

        shown = emptyMap()
        places.sent(places.asTheyStand(listOf("a")) { Begun.LATER }, answered = false)
        assertEquals(mapOf("a" to 0L), toSend.of(listOf(item("a")), null))
        places.sent(places.asTheyStand(listOf("a")) { Begun.LATER })
        assertEquals(emptyMap<String, Long>(), toSend.of(listOf(item("a")), null))
    }

    @Test
    fun `the item it starts with goes with the place asked for, or with none`() = runTest {
        shown = halfHeard("a", "b")
        val items = listOf(item("a"), item("b"))

        val asked = toSend.of(items, StartingAt(MediaItemId("a"), 20 * minute))
        val none = toSend.of(items, StartingAt(MediaItemId("a"), null))

        assertEquals(mapOf("a" to 20 * minute, "b" to 12 * minute), asked)
        assertEquals(mapOf("b" to 12 * minute), none)
    }

    @Test
    fun `an item a shuffle gave its own start goes without a place`() = runTest {
        shown = halfHeard("a", "b")
        randomStarts += "b"

        assertEquals(mapOf("a" to 12 * minute), toSend.of(listOf(item("a"), item("b")), null))
        val startingWithIt = StartingAt(MediaItemId("b"), 33 * minute)
        assertEquals(mapOf("a" to 12 * minute), toSend.of(listOf(item("b"), item("a")), startingWithIt))
    }

    @Test
    fun `a device's place that waits for the phone's player goes along instead of the phone's older one`() = runTest {
        places.arrived(DevicePlacesAnswer("e", 0, now))
        rows.put("waiting", PlayState.InProgress(12 * minute, hour))
        places.sent(places.asTheyStand(listOf("waiting")) { Begun.TOLD })
        now += minute
        val row = DevicePlace(1, "waiting", "🔈 Bar", 40 * minute, hour, atMs = now)
        places.arrived(DevicePlacesAnswer("e", 1, now, listOf(row)))
        shown = halfHeard("waiting")

        assertEquals(mapOf("waiting" to 40 * minute), toSend.of(listOf(item("waiting")), null))
    }

    @Test
    fun `before the lists have their play states the store is asked`() = runTest {
        rows.put("a", PlayState.InProgress(12 * minute, hour))

        assertEquals(mapOf("a" to 12 * minute), toSend.of(listOf(item("a")), null))
    }
}
