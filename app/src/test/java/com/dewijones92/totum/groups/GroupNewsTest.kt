package com.dewijones92.totum.groups

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.group.GroupFeed
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceGroup
import com.dewijones92.totum.domain.SourceGroupId
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.Instant

class GroupNewsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private var now = Instant.parse("2026-10-29T12:00:00Z")
    private val ben = MediaSource.VideoChannel(
        SourceId("ben"),
        "Ben",
        HttpUrl.of("https://www.youtube.com/channel/UCben")
    )
    private val group = SourceGroup(SourceGroupId("travel"), "Travel", listOf(ben))
    private val uploads = mutableListOf<MediaItem>()
    private val notified = mutableListOf<String>()
    private val store = InMemoryGroupNewsStore()
    private val quiet = mutableSetOf<String>()
    private val news =
        GroupNews(store, latest = {
            uploads.toList()
        }, notify = { _, item ->
            notified += item.id.value
            true
        }, clock = { now }, muted = { it.id.value in quiet })

    private fun upload(id: String, at: String) {
        uploads += MediaItem(MediaItemId(id), ben.id, id, Instant.parse(at), duration = null)
    }

    @Test
    fun `the first look only notes the time, so old videos are not announced`() = runTest {
        upload("old", "2026-10-20T10:00:00Z")
        news.check(listOf(group))
        assertEquals(emptyList<String>(), notified)
        assertEquals(0, news.newCount(group.id))
    }

    @Test
    fun `a video published after the last look is new, announced once, and counted`() = runTest {
        news.check(listOf(group))
        upload("fresh", "2026-10-29T15:00:00Z")
        now = Instant.parse("2026-10-29T16:00:00Z")
        news.check(listOf(group))
        news.check(listOf(group))
        assertEquals(listOf("fresh"), notified)
        assertEquals(1, news.newCount(group.id))
    }

    @Test
    fun `a check says what it found, a video in two groups once, and what could not be read`() = runTest {
        val shut = MediaSource.VideoChannel(
            SourceId("shut"),
            "Shut",
            HttpUrl.of("https://www.youtube.com/channel/UCshut"),
        )
        val two = GroupNews(
            InMemoryGroupNewsStore(),
            latest = { if (it.id == shut.id) throw IOException("no answer") else uploads.toList() },
            notify = { _, _ -> true },
            clock = { now },
        )
        val groups = listOf(group, SourceGroup(SourceGroupId("trains"), "Trains", listOf(ben, shut)))
        upload("old", "2026-10-20T10:00:00Z")
        assertEquals("nothing new", two.check(groups).inWords())
        upload("fresh", "2026-10-29T15:00:00Z")
        now = Instant.parse("2026-10-29T16:00:00Z")
        assertEquals("1 new, could not be read: 1", two.check(groups).inWords())
        assertEquals("nothing new, could not be read: 1", two.check(groups).inWords())
    }

    @Test
    fun `a quiet group posts nothing but still counts its news, and stays quiet about it when turned back on`() =
        runTest {
            news.check(listOf(group))
            quiet += group.id.value
            upload("hushed", "2026-10-29T15:00:00Z")
            now = Instant.parse("2026-10-29T16:00:00Z")
            news.check(listOf(group))
            assertEquals(emptyList<String>(), notified)
            assertEquals(1, news.newCount(group.id))
            quiet.clear()
            news.check(listOf(group))
            assertEquals(emptyList<String>(), notified)
            upload("loud", "2026-10-29T17:00:00Z")
            now = Instant.parse("2026-10-29T18:00:00Z")
            news.check(listOf(group))
            assertEquals(listOf("loud"), notified)
        }

    @Test
    fun `a group opened before its first check still announces what was published since it was opened`() = runTest {
        news.opened(group.id)
        upload("between", "2026-10-29T12:30:00Z")
        now = Instant.parse("2026-10-29T13:00:00Z")

        news.check(listOf(group))

        assertEquals(listOf("between"), notified)
        assertEquals(1, news.newCount(group.id))
    }

    @Test
    fun `a group opened before its first check does not announce what was published before it was opened`() = runTest {
        upload("before", "2026-10-29T11:00:00Z")
        news.opened(group.id)
        now = Instant.parse("2026-10-29T13:00:00Z")

        news.check(listOf(group))

        assertEquals(emptyList<String>(), notified)
        assertEquals(0, news.newCount(group.id))
    }

    @Test
    fun `opening the group clears the count and says since when, for the markers`() = runTest {
        news.check(listOf(group))
        upload("fresh", "2026-10-29T15:00:00Z")
        now = Instant.parse("2026-10-29T16:00:00Z")
        news.check(listOf(group))

        val since = news.opened(group.id)

        assertEquals(Instant.parse("2026-10-29T12:00:00Z"), since)
        assertEquals(0, news.newCount(group.id))
        assertEquals(now, news.opened(group.id))
    }

    @Test
    fun `what was new last time is known at start-up, before any check`() = runTest {
        val saved =
            InMemoryGroupNewsStore(
                mapOf("travel" to GroupNewsState(seenAt = 1L, freshBy = mapOf("ben" to listOf("a", "b"))))
            )
        val started = GroupNews(saved, latest = { null }, notify = { _, _ -> true }, clock = { now })
        started.warm()
        assertEquals(2, started.newCount(group.id))
    }

    @Test
    fun `a deleted group's count is forgotten, so no badge is left behind`() = runTest {
        news.check(listOf(group))
        upload("fresh", "2026-10-29T15:00:00Z")
        now = Instant.parse("2026-10-29T16:00:00Z")
        news.check(listOf(group))
        assertEquals(1, news.newCount(group.id))

        news.check(emptyList())

        assertEquals(0, news.states.value.values.sumOf { it.fresh.size })
    }

    @Test
    fun `a channel that cannot be read keeps what it already had new`() = runTest {
        var reachable = true
        val flaky =
            GroupNews(
                store,
                latest = { if (reachable) uploads.toList() else null },
                notify = { _, _ -> true },
                clock = { now }
            )
        flaky.check(listOf(group))
        upload("fresh", "2026-10-29T15:00:00Z")
        now = Instant.parse("2026-10-29T16:00:00Z")
        flaky.check(listOf(group))
        reachable = false
        flaky.check(listOf(group))
        assertEquals(1, flaky.newCount(group.id))
    }

    @Test
    fun `opening the group while a check is reading does not bring the count back`() = runTest {
        lateinit var racing: GroupNews
        racing = GroupNews(
            InMemoryGroupNewsStore(),
            latest = {
                racing.opened(group.id)
                uploads.toList()
            },
            notify = { _, _ -> true },
            clock = { now },
        )
        racing.check(listOf(group))
        upload("fresh", "2026-10-29T15:00:00Z")
        now = Instant.parse("2026-10-29T16:00:00Z")
        racing.check(listOf(group))
        assertEquals(0, racing.newCount(group.id))
    }

    @Test
    fun `a channel added to an old group only counts what it uploads after joining`() = runTest {
        news.check(listOf(group))
        now = Instant.parse("2026-10-29T16:00:00Z")
        val cat = MediaSource.VideoChannel(SourceId("cat"), "Cat", HttpUrl.of("https://www.youtube.com/channel/UCcat"))
        val catUploads =
            listOf(
                MediaItem(
                    MediaItemId("cat-old"),
                    cat.id,
                    "cat-old",
                    Instant.parse("2026-10-29T13:00:00Z"),
                    duration = null
                )
            )
        val withCat = GroupNews(
            store,
            latest = { source -> if (source.id == cat.id) catUploads else uploads.toList() },
            notify = { _, item ->
                notified += item.id.value
                true
            },
            clock = { now },
        )
        withCat.check(listOf(group.copy(sources = group.sources + cat)))
        assertEquals(emptyList<String>(), notified)
        assertEquals(0, withCat.newCount(group.id))
    }

    @Test
    fun `a group never looked at has no since`() = runTest {
        assertNull(news.opened(group.id))
    }

    @Test
    fun `a notification that could not be posted is tried again next time`() = runTest {
        var allowed = false
        val picky =
            GroupNews(store, latest = {
                uploads.toList()
            }, notify = { _, item ->
                if (allowed) notified += item.id.value
                allowed
            }, clock = { now })
        picky.check(listOf(group))
        upload("fresh", "2026-10-29T15:00:00Z")
        now = Instant.parse("2026-10-29T16:00:00Z")
        picky.check(listOf(group))
        allowed = true
        picky.check(listOf(group))
        assertEquals(listOf("fresh"), notified)
    }

    @Test
    fun `a video published seconds before the group was opened is still announced by the next check, once`() = runTest {
        news.check(listOf(group))
        now = Instant.parse("2026-10-29T15:00:00Z")
        news.check(listOf(group))
        upload("fresh", "2026-10-29T15:00:27Z")
        now = Instant.parse("2026-10-29T15:01:14Z")
        news.opened(group.id)
        now = Instant.parse("2026-10-29T15:55:14Z")

        news.check(listOf(group))
        news.check(listOf(group))

        assertEquals(listOf("fresh"), notified)
        assertEquals("opening it was the look, so the badge stays cleared", 0, news.newCount(group.id))
    }

    @Test
    fun `what was announced is never announced again, whoever opens the group`() = runTest {
        news.check(listOf(group))
        upload("fresh", "2026-10-29T15:00:00Z")
        now = Instant.parse("2026-10-29T16:00:00Z")
        news.check(listOf(group))
        news.opened(group.id)
        now = Instant.parse("2026-10-29T17:00:00Z")
        news.check(listOf(group))

        assertEquals(listOf("fresh"), notified)
    }

    @Test
    fun `a video older than two days when first seen is counted, not announced, and the check says why`() = runTest {
        news.check(listOf(group))
        upload("stale", "2026-10-29T13:00:00Z")
        now = Instant.parse("2026-11-02T12:00:00Z")
        val lines = mutableListOf<String>()
        val previous = com.dewijones92.totum.common.Diag.sink
        com.dewijones92.totum.common.Diag.sink =
            com.dewijones92.totum.common.Diag.Sink { _, tag, message, _ -> if (tag == "group") lines += message }
        try {
            news.check(listOf(group))
        } finally {
            com.dewijones92.totum.common.Diag.sink = previous
        }

        assertEquals(emptyList<String>(), notified)
        val said = lines.single { "not announced" in it }
        assertEquals(said, true, "1 not announced" in said && "older than 48 h" in said)
    }

    @Test
    fun `background check persists newly discovered videos into GroupFeed immediately while surviving 503`() =
        runTest {
            val second = MediaSource.VideoChannel(
                SourceId("second"),
                "Second Channel",
                HttpUrl.of("https://www.youtube.com/channel/UCsecond000000000000000"),
            )
            val both = SourceGroup(SourceGroupId("both"), "News Group", listOf(ben, second))
            val file = folder.root.resolve("group-feed.json")
            val feed = GroupFeed(
                { source ->
                    if (source.id == second.id) {
                        listOf(
                            MediaItem(
                                MediaItemId("kept-second"),
                                second.id,
                                "Kept From Second",
                                Instant.parse("2026-10-28T10:00:00Z"),
                                duration = null,
                                mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=keptSecond1"),
                            ),
                        )
                    } else {
                        emptyList()
                    }
                },
                file,
                Dispatchers.Unconfined,
            )
            feed.itemsFor(both)

            val wired = GroupNews(
                InMemoryGroupNewsStore(),
                latest = { source ->
                    if (source.id == second.id) {
                        throw IOException("HTTP 503")
                    } else {
                        listOf(
                            MediaItem(
                                MediaItemId("fresh-ben"),
                                SourceId("https://www.youtube.com/channel/UCben"),
                                "Fresh Upload",
                                Instant.parse("2026-10-29T15:00:00Z"),
                                duration = null,
                                mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=freshBen001"),
                            ),
                        )
                    }
                },
                notify = { _, _ -> true },
                clock = { now },
                onRead = feed::mergeFetched,
            )
            wired.check(listOf(both))
            now = Instant.parse("2026-10-29T16:00:00Z")
            wired.check(listOf(both))

            val reopened = GroupFeed({ emptyList() }, file, Dispatchers.Unconfined).lastKnown(both)!!
            assertEquals(listOf("Fresh Upload", "Kept From Second"), reopened.map { it.title })
        }
}
