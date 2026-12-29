package com.dewijones92.totum.backup

import com.dewijones92.totum.ai.FOR_YOU_PLAYLIST
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.Backup
import com.dewijones92.totum.data.backup.BackupCodec
import com.dewijones92.totum.data.backup.BackupReadResult
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.group.FakeSourceGroupStore
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.labels.LabelBook
import com.dewijones92.totum.data.labels.fake.InMemoryItemLabelStore
import com.dewijones92.totum.data.playlist.LocalPlaylistStore
import com.dewijones92.totum.data.playlist.SharingTestDevice
import com.dewijones92.totum.data.playlist.TestPi
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.subscription.fake.InMemorySubscriptionStore
import com.dewijones92.totum.domain.AlbumRef
import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import com.dewijones92.totum.domain.Voices
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.stars.STARRED_PLAYLIST
import com.dewijones92.totum.stars.STARRED_PLAYLIST_NAME
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class BackupServiceTest {

    private fun item(id: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("src"),
        title = "Item $id",
        publishedAt = null,
        duration = null,
        author = "The Rest Is Potatoes",
        publisher = "Gatehanger",
        mediaUrl = HttpUrl.of("https://cdn.example.com/$id.mp3"),
    )

    private fun playable(id: String) = PlayableItem(item(id), PlayHandle.Podcast())

    private fun feed(id: String) = Subscription(
        source = MediaSource.PodcastFeed(
            id = SourceId(id),
            title = "Feed $id",
            feedUrl = HttpUrl.of(id),
            websiteUrl = null,
            publisher = "Gatehanger",
        ),
        subscribedAt = Instant.ofEpochMilli(1_600_000_000_000),
    )

    private inner class Fixture {
        val subscriptions = InMemorySubscriptionStore()
        val playlists = InMemoryLocalPlaylistStore()
        val queue = InMemoryQueueStore()
        var nowMs = 1_700_000_000_000
        val progress = InMemoryPlaybackProgressStore(now = { nowMs })
        var settings = mapOf("playbackMode" to "AUDIO")
        val groups = FakeSourceGroupStore()
        val history = InMemoryPlayHistoryStore()
        val downloads = FakeDownloadManager()
        val labels = InMemoryItemLabelStore()

        fun service(playlists: LocalPlaylistStore = this.playlists) = BackupService(
            subscriptions = subscriptions,
            playlists = playlists,
            queueStore = queue,
            progress = progress,
            settings = object : BackupService.BackupSettings {
                override fun export() = settings
                override fun restore(values: Map<String, String>) {
                    settings = values
                }
            },
            appVersion = "test",
            now = { nowMs },
            extras = BackupService.Extras(
                groups = groups,
                history = history,
                downloads = downloads,
                forYouName = "🤖 For you",
                labels = LabelBook(labels, scope),
            ),
        )
    }

    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @After
    fun stop() = scope.cancel()

    @Test
    fun `labels set by hand travel in a backup, and those that a feed gave do not`() = runTest {
        val from = Fixture()
        val clip = Said(Voices.ONE, Clip.Of())
        from.labels.say(LabelSource.YOU, mapOf(MediaItemId("a") to clip, MediaItemId("b") to Said(clip = Clip.Not)))
        from.labels.say(LabelSource.SHOW, mapOf(MediaItemId("read") to Said(Voices.SEVERAL)))
        from.labels.sayOfSource(LabelSource.YOU, "https://lamps.example.com/feed", Said(Voices.SEVERAL))
        val file = BackupCodec.encode(from.service().create())

        val onto = Fixture()
        val summary = onto.service().restore((BackupCodec.decode(file) as BackupReadResult.Ok).backup)

        assertEquals(3, summary.labels)
        val here = onto.labels.observe().first()
        val onItems = here.ofItems.map { (id, labels) -> id.value to labels.byHand }.toMap()
        assertEquals(mapOf("a" to clip, "b" to Said(clip = Clip.Not)), onItems)
        assertEquals(Said(Voices.SEVERAL), here.ofSources.getValue("https://lamps.example.com/feed").byHand)
    }

    @Test
    fun `a cancelled download travels in a backup and is still remembered after a restore`() = runTest {
        val from = Fixture()
        from.downloads.rememberCancelled(listOf(MediaItemId("film-a"), MediaItemId("film-b")))
        val file = BackupCodec.encode(from.service().create(includeQueue = false))

        val onto = Fixture()
        onto.downloads.rememberCancelled(listOf(MediaItemId("already-here")))
        onto.service().restore((BackupCodec.decode(file) as BackupReadResult.Ok).backup)

        assertEquals(
            setOf(MediaItemId("film-a"), MediaItemId("film-b"), MediaItemId("already-here")),
            onto.downloads.cancelledByUser.value,
        )
    }

    @Test
    fun `a backup with no cancel list restores no cancels and keeps this device's own`() = runTest {
        val onto = Fixture()
        onto.downloads.rememberCancelled(listOf(MediaItemId("already-here")))

        val summary = onto.service().restore(Backup())

        assertEquals(setOf(MediaItemId("already-here")), onto.downloads.cancelledByUser.value)
        assertEquals(0, summary.cancelledDownloads)
    }

    @Test
    fun `a new cancel makes the backup change`() = runTest {
        val fixture = Fixture()
        val flow = fixture.service().changes().single { it.first == "cancelledDownloads" }.second

        assertEquals(emptySet<MediaItemId>(), flow.first())
        fixture.downloads.rememberCancelled(listOf(MediaItemId("film-a")))
        assertEquals(setOf(MediaItemId("film-a")), flow.first())
    }

    @Test
    fun `groups and history travel in a backup and merge without duplicates`() = runTest {
        val from = Fixture()
        val news = from.groups.create("News")
        from.groups.toggleMember(news, feed("https://a.example/rss").source)
        from.groups.toggleMember(news, feed("https://b.example/rss").source)
        from.history.record(playable("old"))
        from.history.record(playable("new"))
        val backup = from.service().create(includeQueue = false)

        val to = Fixture()
        val existing = to.groups.create("News")
        to.groups.toggleMember(existing, feed("https://a.example/rss").source)
        to.history.record(playable("new"))
        val summary = to.service().restore(backup)

        assertEquals(1, summary.groupMembers)
        assertEquals(1, summary.history)
        assertEquals(
            listOf("https://a.example/rss", "https://b.example/rss"),
            to.groups.observeGroups().first().single().sources.map { it.id.value }
        )
        assertEquals(setOf("old", "new"), to.history.observe().first().map { it.item.id.value }.toSet())
    }

    @Test
    fun `a restored history goes under what this phone played, in the order it was in`() = runTest {
        val from = Fixture()
        listOf("oldest", "older", "both").forEach { from.history.record(playable(it)) }

        val onto = Fixture()
        listOf("both", "today").forEach { onto.history.record(playable(it)) }
        onto.service().restore(from.service().create())

        assertEquals(
            listOf("today", "both", "older", "oldest"),
            onto.history.observe().first().map { it.item.id.value },
        )
    }

    @Test
    fun `a full history keeps what this phone played and says that nothing was put back`() = runTest {
        val from = Fixture()
        from.history.record(playable("from-the-file"))

        val onto = Fixture()
        val own = List(HISTORY_HELD) { "own-$it" }
        own.forEach { onto.history.record(playable(it)) }
        val summary = onto.service().restore(from.service().create())

        assertEquals(own.toSet(), onto.history.observe().first().mapTo(mutableSetOf()) { it.item.id.value })
        assertEquals(0, summary.history)
    }

    @Test
    fun `a silenced group is still silenced on a phone where a restore makes it anew`() = runTest {
        val from = Fixture()
        from.groups.create("Loud")
        val quiet = from.groups.create("Quiet")
        val silenced = InMemoryAppPreferences().apply { setGroupNotifications(quiet.value, false) }
        from.settings = silenced.asBackupSettings().export()
        val file = BackupCodec.encode(from.service().create())

        val onto = Fixture()
        listOf("Mine", "Also mine", "And this").forEach { onto.groups.create(it) }
        onto.service().restore((BackupCodec.decode(file) as BackupReadResult.Ok).backup)

        val phone = InMemoryAppPreferences().apply { asBackupSettings().restore(onto.settings) }
        val names = onto.groups.observeGroups().first().associate { it.id.value to it.name }
        assertEquals(listOf("Quiet"), phone.settings.value.quietGroups.map { names[it] })
    }

    @Test
    fun `an older backup, which names no group, still silences the groups of the phone that wrote it`() = runTest {
        val phone = Fixture()
        phone.groups.create("Quiet")
        phone.settings = mapOf("quietGroups" to "group-0")
        val made = phone.service().create()
        val older = made.copy(groups = made.groups.map { it.copy(id = null) })

        phone.service().restore(older)

        assertEquals("group-0", phone.settings["quietGroups"])
    }

    @Test
    fun `a Drive backup leaves the queue out`() = runTest {
        val from = Fixture()
        from.queue.save(QueueSnapshot(listOf(QueueEntry(playable("q")))))
        assertEquals(emptyList<Any>(), from.service().create(includeQueue = false).queue)
        assertEquals(1, from.service().create().queue.size)
    }

    @Test
    fun `a backup carries subscriptions, playlists, queue and progress`() = runTest {
        val from = Fixture()
        from.subscriptions.saveSource(feed("https://a.example/rss"), emptyList())
        val list = from.playlists.create("Later")
        from.playlists.addItem(list, playable("one"))
        from.queue.save(QueueSnapshot(listOf(QueueEntry(playable("two")))))
        from.progress.save(MediaItemId("three"), positionMs = 30_000, durationMs = 600_000)

        val backup = from.service().create()

        assertEquals(1, backup.subscriptions.size)
        assertEquals(listOf("Later"), backup.playlists.map { it.name })
        assertEquals(listOf("one"), backup.playlists.single().items.map { it.itemId })
        assertEquals(listOf("two"), backup.queue.map { it.itemId })
        assertEquals(listOf("three"), backup.progress.map { it.itemId })
        assertEquals("AUDIO", backup.settings["playbackMode"])
    }

    @Test
    fun `the queue's groups travel in a backup, and a copy without the queue carries none`() = runTest {
        val from = Fixture()
        val blonk = QueueGroup("g", "Blonk")
        val rows = listOf(
            QueueEntry(playable("one"), blonk),
            QueueEntry(playable("two")),
            QueueEntry(playable("three"), blonk),
        )
        from.queue.save(QueueSnapshot(rows))
        val file = BackupCodec.encode(from.service().create())

        val onto = Fixture()
        onto.service().restore((BackupCodec.decode(file) as BackupReadResult.Ok).backup)

        assertEquals(listOf(blonk, null, blonk), onto.queue.load().entries.map { it.group })
        assertEquals(emptyList<Any>(), from.service().create(includeQueue = false).queueGroups)
    }

    /** The whole point: a backup taken on one device rebuilds the library on another. */
    @Test
    fun `restoring onto an empty device rebuilds it`() = runTest {
        val from = Fixture()
        from.subscriptions.saveSource(feed("https://a.example/rss"), emptyList())
        val list = from.playlists.create("Later")
        from.playlists.addItem(list, playable("one"))
        from.queue.save(QueueSnapshot(listOf(QueueEntry(playable("two")))))
        val file = BackupCodec.encode(from.service().create())

        val onto = Fixture()
        val decoded = BackupCodec.decode(file) as BackupReadResult.Ok
        val summary = onto.service().restore(decoded.backup)

        assertEquals(1, summary.subscriptions)
        assertEquals(1, summary.playlists)
        assertEquals(
            listOf("Feed https://a.example/rss"),
            onto.subscriptions.observeSubscriptions().first().map {
                it.source.title
            }
        )
        assertEquals(listOf("Later"), onto.playlists.observePlaylists().first().map { it.name })
        assertEquals(listOf("two"), onto.queue.load().entries.map { it.item.item.id.value })
        assertEquals(mapOf("playbackMode" to "AUDIO"), onto.settings)
    }

    @Test
    fun `playlists come back in the order they were in, newest first, above the ones already here`() = runTest {
        val from = Fixture()
        listOf("Oldest", "Middle", "Newest").forEach { from.playlists.create(it) }
        val shown = from.playlists.observePlaylists().first().map { it.name }

        val onto = Fixture()
        onto.playlists.create("Here already")
        onto.service().restore(from.service().create())

        assertEquals(listOf("Newest", "Middle", "Oldest"), shown)
        assertEquals(shown + "Here already", onto.playlists.observePlaylists().first().map { it.name })
    }

    @Test
    fun `restoring merges stars into this device's own starred list`() = runTest {
        val from = Fixture()
        from.playlists.ensure(STARRED_PLAYLIST, STARRED_PLAYLIST_NAME)
        from.playlists.addItem(STARRED_PLAYLIST, playable("starred-there"))
        val file = BackupCodec.encode(from.service().create())

        val onto = Fixture()
        onto.playlists.ensure(STARRED_PLAYLIST, STARRED_PLAYLIST_NAME)
        onto.playlists.addItem(STARRED_PLAYLIST, playable("starred-here"))
        onto.service().restore((BackupCodec.decode(file) as BackupReadResult.Ok).backup)

        assertEquals(listOf(STARRED_PLAYLIST), onto.playlists.observePlaylists().first().map { it.id })
        assertEquals(
            setOf("starred-here", "starred-there"),
            onto.playlists.observeItems(STARRED_PLAYLIST).first().mapTo(mutableSetOf()) { it.item.id.value },
        )
    }

    @Test
    fun `restoring onto a device with no stars yet puts them in the starred list, not a copy`() = runTest {
        val from = Fixture()
        from.playlists.ensure(STARRED_PLAYLIST, STARRED_PLAYLIST_NAME)
        from.playlists.addItem(STARRED_PLAYLIST, playable("starred-there"))
        val file = BackupCodec.encode(from.service().create())

        val onto = Fixture()
        onto.service().restore((BackupCodec.decode(file) as BackupReadResult.Ok).backup)

        assertEquals(listOf(STARRED_PLAYLIST), onto.playlists.observePlaylists().first().map { it.id })
    }

    @Test
    fun `the generated playlist comes back as itself, so it is not shared as one that somebody made`() = runTest {
        val from = Fixture()
        from.playlists.ensure(FOR_YOU_PLAYLIST, "🤖 For you")
        from.playlists.addItem(FOR_YOU_PLAYLIST, playable("a-pick"))
        val file = BackupCodec.encode(from.service().create())

        val onto = Fixture()
        onto.service().restore((BackupCodec.decode(file) as BackupReadResult.Ok).backup)

        assertEquals(listOf(FOR_YOU_PLAYLIST), onto.playlists.observePlaylists().first().map { it.id })
    }

    @Test
    fun `a phone that only heard of its playlists from another device is still a new phone`() = runTest {
        val pi = TestPi()
        val old = SharingTestDevice("tablet", pi)
        old.store.addItem(old.store.create("Road"), playable("one"))
        old.sync()
        val new = SharingTestDevice("phone", pi)
        assertTrue(Fixture().service(new.store).isANewPhone())
        new.sync()
        assertEquals(mapOf("Road" to listOf("one")), new.shows())

        assertTrue("nothing was made here", Fixture().service(new.store).isANewPhone())
        assertFalse(Fixture().service(old.store).isANewPhone())
        new.store.addItem(new.list("Road"), playable("two"))
        assertFalse("somebody uses it now", Fixture().service(new.store).isANewPhone())
    }

    @Test
    fun `a restore goes to the other devices, but brings back nothing they removed since`() = runTest {
        val pi = TestPi()
        val phone = SharingTestDevice("phone", pi)
        val tablet = SharingTestDevice("tablet", pi)
        val road = phone.store.create("Road")
        phone.store.addItem(road, playable("removed-since"))
        phone.store.addItem(road, playable("kept"))
        val file = Fixture().service(phone.store).create()
        phone.sync()
        tablet.sync()
        tablet.store.removeItem(tablet.list("Road"), MediaItemId("removed-since"))
        tablet.sync()
        phone.sync()
        val restored = file.copy(playlists = file.playlists + file.playlists.map { it.copy(name = "Only in the file") })

        Fixture().service(phone.store).restore(restored)
        phone.sync()
        tablet.sync()

        assertEquals(listOf("kept"), phone.shows()["Road"])
        assertEquals(phone.shows(), tablet.shows())
        assertEquals(listOf("removed-since", "kept"), tablet.shows()["Only in the file"])
    }

    @Test
    fun `the copy before the first join holds the playlists alone and is read by the usual restore`() = runTest {
        val from = Fixture()
        from.playlists.addItem(from.playlists.create("Road"), playable("one"))
        val file = BackupCodec.encode(from.service().createOfPlaylists())

        val copy = (BackupCodec.decode(file) as BackupReadResult.Ok).backup
        assertEquals(emptyMap<String, String>(), copy.settings)
        val onto = Fixture()
        onto.service().restore(copy)

        val road = onto.playlists.observePlaylists().first().single()
        assertEquals("Road", road.name)
        assertEquals(listOf("one"), onto.playlists.observeItems(road.id).first().map { it.item.id.value })
        assertEquals(mapOf("playbackMode" to "AUDIO"), onto.settings)
    }

    /**
     * A restored row must carry BOTH names, because nothing can put them back: a podcast enclosure
     * is never re-resolved and a restored queue row is never synced from its feed again. The backup
     * file was the SIXTH place an item is persisted and the only one the v22 publisher change
     * missed, so an export/restore silently dropped the network's name for ever — while the five
     * database tables kept it, which is the "same item reads differently depending which list you
     * reached it from" defect that change exists to fix.
     */
    @Test
    fun `a backup from before v26 restores a search video under its bare id, progress and all`() = runTest {
        val watch = "https://www.youtube.com/watch?v=BNMKGYiJpvg"
        val video = PlayableItem(item(watch).copy(mediaUrl = null), PlayHandle.Video(HttpUrl.of(watch)))
        val from = Fixture()
        from.queue.save(QueueSnapshot(listOf(QueueEntry(video))))
        from.progress.save(MediaItemId(watch), 30_000, 200_000)
        val file = BackupCodec.encode(from.service().create())

        val onto = Fixture()
        onto.service().restore((BackupCodec.decode(file) as BackupReadResult.Ok).backup)

        assertEquals("BNMKGYiJpvg", onto.queue.load().entries.single().item.item.id.value)
        assertEquals(30_000L, onto.progress.resumePositionMs(MediaItemId("BNMKGYiJpvg")))
    }

    @Test
    fun `a song's album survives a backup`() = runTest {
        val song = playable("song1").let { it.copy(item = it.item.copy(album = AlbumRef("MPREb_x", "Recital"))) }
        val from = Fixture()
        from.queue.save(QueueSnapshot(listOf(QueueEntry(song))))
        val file = BackupCodec.encode(from.service().create())

        val onto = Fixture()
        onto.service().restore((BackupCodec.decode(file) as BackupReadResult.Ok).backup)

        assertEquals(AlbumRef("MPREb_x", "Recital"), onto.queue.load().entries.single().item.item.album)
    }

    @Test
    fun `a restored queue row keeps its date and views, as every other stored row does`() = runTest {
        val dated = playable("v1").let {
            it.copy(
                item = it.item.copy(
                    publishedAt = java.time.Instant.parse("2026-10-30T12:00:00Z"),
                    publishedText = "1 day ago",
                    viewsText = "1.2K views",
                ),
            )
        }
        val from = Fixture()
        from.queue.save(QueueSnapshot(listOf(QueueEntry(dated))))
        val file = BackupCodec.encode(from.service().create())

        val onto = Fixture()
        onto.service().restore((BackupCodec.decode(file) as BackupReadResult.Ok).backup)

        val restored = onto.queue.load().entries.single().item.item
        assertEquals(java.time.Instant.parse("2026-10-30T12:00:00Z"), restored.publishedAt)
        assertEquals("1 day ago", restored.publishedText)
        assertEquals("1.2K views", restored.viewsText)
    }

    @Test
    fun `a restored queue row keeps the show AND its publisher`() = runTest {
        val from = Fixture()
        from.queue.save(QueueSnapshot(listOf(QueueEntry(playable("ep1")))))
        val file = BackupCodec.encode(from.service().create())

        val onto = Fixture()
        onto.service().restore((BackupCodec.decode(file) as BackupReadResult.Ok).backup)

        val restored = onto.queue.load().entries.single().item.item
        assertEquals("The Rest Is Potatoes", restored.author)
        assertEquals("Gatehanger", restored.publisher)
    }

    /**
     * Additive, not destructive: restoring the wrong file must never remove a library.
     * This is the property that makes restore safe to try.
     */
    /**
     * A restored FEED keeps its publisher too, not just the items.
     *
     * It heals on the next refresh, unlike a queue row — but until then the show's own page would
     * name the show and nothing else, which is the gap this whole change exists to close.
     */
    @Test
    fun `a restored subscription keeps its publisher`() = runTest {
        val from = Fixture()
        from.subscriptions.saveSource(feed("https://a.example/rss"), emptyList())
        val file = BackupCodec.encode(from.service().create())

        val onto = Fixture()
        onto.service().restore((BackupCodec.decode(file) as BackupReadResult.Ok).backup)

        val source = onto.subscriptions.observeSubscriptions().first().single().source
        assertEquals("Gatehanger", (source as MediaSource.PodcastFeed).publisher)
    }

    @Test
    fun `restoring never removes what is already there`() = runTest {
        val onto = Fixture()
        onto.subscriptions.saveSource(feed("https://mine.example/rss"), emptyList())
        onto.playlists.create("Mine")

        val from = Fixture()
        from.subscriptions.saveSource(feed("https://theirs.example/rss"), emptyList())
        from.playlists.create("Theirs")
        onto.service().restore(from.service().create())

        val subs = onto.subscriptions.observeSubscriptions().first().map { it.source.id.value }
        assertTrue("kept mine: $subs", "https://mine.example/rss" in subs)
        assertTrue("added theirs: $subs", "https://theirs.example/rss" in subs)
        assertEquals(
            setOf("Mine", "Theirs"),
            onto.playlists.observePlaylists().first().mapTo(mutableSetOf()) { it.name }
        )
    }

    /** A subscription already present is not duplicated, so restoring twice is harmless. */
    @Test
    fun `restoring the same backup twice changes nothing the second time`() = runTest {
        val from = Fixture()
        from.subscriptions.saveSource(feed("https://a.example/rss"), emptyList())
        from.playlists.create("Later")
        val backup = from.service().create()

        val onto = Fixture()
        onto.service().restore(backup)
        val second = onto.service().restore(backup)

        assertEquals(0, second.subscriptions)
        assertEquals(0, second.playlists)
        assertEquals(1, onto.subscriptions.observeSubscriptions().first().size)
        assertEquals(1, onto.playlists.observePlaylists().first().size)
    }

    /** An order cannot be merged, so an empty backup queue leaves the current one alone. */
    @Test
    fun `a backup with no queue does not clear the current one`() = runTest {
        val onto = Fixture()
        onto.queue.save(QueueSnapshot(listOf(QueueEntry(playable("mine")))))

        onto.service().restore(Fixture().service().create())

        assertEquals(listOf("mine"), onto.queue.load().entries.map { it.item.item.id.value })
    }

    private val film = MediaItemId("film")

    private suspend fun Fixture.watchedTo(minutes: Int, id: MediaItemId = film) =
        progress.save(id, minutes * MINUTE_MS, 90 * MINUTE_MS)

    private suspend fun Fixture.file(): Backup =
        (BackupCodec.decode(BackupCodec.encode(service().create())) as BackupReadResult.Ok).backup

    private suspend fun Fixture.minutesIn(id: MediaItemId = film) = progress.resumePositionMs(id)?.div(MINUTE_MS)

    @Test
    fun `restoring an older file does not move a newer place on the phone backwards`() = runTest {
        val phone = Fixture()
        phone.watchedTo(10)
        phone.progress.save(MediaItemId("untouched"), 5 * MINUTE_MS, 90 * MINUTE_MS)
        val file = phone.file()
        phone.nowMs += HOUR_MS
        phone.watchedTo(70)

        val summary = phone.service().restore(file)

        assertEquals(70L, phone.minutesIn())
        assertEquals("only the newer one is kept", 1, summary.keptNewer)
        assertEquals("the other place came from the file", 1, summary.progressEntries)
    }

    @Test
    fun `a newer file moves an older place on the phone forwards`() = runTest {
        val phone = Fixture()
        phone.watchedTo(10)
        val other = Fixture()
        other.nowMs += HOUR_MS
        other.watchedTo(70)
        phone.nowMs += 2 * HOUR_MS

        val summary = phone.service().restore(other.file())

        assertEquals(70L, phone.minutesIn())
        assertEquals(0, summary.keptNewer)
    }

    @Test
    fun `an older file restored first does not make a newer one lose`() = runTest {
        val source = Fixture()
        source.watchedTo(10)
        val older = source.file()
        source.nowMs += HOUR_MS
        source.watchedTo(70)
        val newer = source.file()

        val phone = Fixture()
        phone.nowMs += 5 * HOUR_MS
        phone.service().restore(older)
        assertEquals(10L, phone.minutesIn())
        val second = phone.service().restore(newer)

        assertEquals("the first restore must not have stamped its place as the newest", 70L, phone.minutesIn())
        assertEquals(0, second.keptNewer)
    }

    @Test
    fun `a file with no times is judged by when the backup was made`() = runTest {
        val source = Fixture()
        source.watchedTo(30)
        source.progress.save(MediaItemId("later"), 30 * MINUTE_MS, 90 * MINUTE_MS)
        val file = source.file()
        val old = file.copy(progress = file.progress.map { it.copy(updatedAtEpochMs = null) })

        val phone = Fixture()
        phone.nowMs -= HOUR_MS
        phone.watchedTo(10)
        phone.nowMs += 2 * HOUR_MS
        phone.watchedTo(70, MediaItemId("later"))
        val summary = phone.service().restore(old)

        assertEquals("saved before the backup, so the file wins", 30L, phone.minutesIn())
        assertEquals("saved after it, so the phone wins", 70L, phone.minutesIn(MediaItemId("later")))
        assertEquals(1, summary.keptNewer)
    }

    @Test
    fun `finished entries follow the same rule`() = runTest {
        val source = Fixture()
        source.watchedTo(10)
        source.progress.setPlayed(MediaItemId("done"), true)
        val file = source.file()

        val phone = Fixture()
        phone.nowMs += HOUR_MS
        phone.progress.setPlayed(film, true)
        phone.watchedTo(20, MediaItemId("done"))
        val summary = phone.service().restore(file)

        assertEquals(PlayState.Played, phone.progress.playState(film))
        assertEquals("a replay here is not marked finished again", 20L, phone.minutesIn(MediaItemId("done")))
        assertEquals(2, summary.keptNewer)

        val empty = Fixture()
        empty.service().restore(file)
        assertEquals(PlayState.Played, empty.progress.playState(MediaItemId("done")))
    }

    private companion object {
        const val MINUTE_MS = 60_000L
        const val HOUR_MS = 60 * MINUTE_MS

        /** What a history store holds at most. */
        const val HISTORY_HELD = 50
    }
}
