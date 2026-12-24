package com.dewijones92.totum.downloads

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.OfflineCount
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.home.FakeHomeApi
import com.dewijones92.totum.downloads.home.HomeDownloads
import com.dewijones92.totum.downloads.home.NoHomeNotices
import com.dewijones92.totum.downloads.home.PhoneSide
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.settings.DownloadPlace
import com.dewijones92.totum.settings.InMemoryAppPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionDownloadsTest {

    private class Rig(private val scope: TestScope, withHome: Boolean = false) {
        val prefs = InMemoryAppPreferences()
        val downloads = FakeDownloadManager()
        val api = FakeHomeApi()
        val operations = Operations()
        val home = HomeDownloads(
            api.takeIf { withHome },
            PhoneSide({ null }, { emptyList() }, { true }),
            downloads,
            Operations(),
            NoHomeNotices,
            scope,
        )
        val episodes = EpisodeDownloads(downloads, scope, home = home)
        val collections = CollectionDownloads(
            downloads,
            episodes,
            DownloadChooser(prefs, downloads, scope, home),
            scope,
            operations,
        )
        val nothing = mutableListOf<CollectionDownloads.NothingToFetch>()

        init {
            scope.backgroundScope.launch(UnconfinedTestDispatcher(scope.testScheduler)) {
                collections.nothingToFetch.collect { nothing += it }
            }
        }

        fun ask(vararg items: PlayableItem) {
            collections.ask("Road trip", "a test", items.toList())
            settle()
        }

        fun sayYes() {
            collections.confirm(collections.confirming.value!!)
            settle()
        }

        fun settle() = scope.testScheduler.advanceUntilIdle()

        val fetched get() = downloads.requested.map { it.first.value to it.second }
    }

    private fun video(id: String, kind: MediaContentKind = MediaContentKind.STANDARD): PlayableItem {
        val url = HttpUrl.of("https://www.youtube.com/watch?v=$id")
        return PlayableItem(item(id, url).copy(contentKind = kind), PlayHandle.Video(url))
    }

    private fun song(id: String) = video(id, MediaContentKind.MUSIC)

    private fun episode(id: String) =
        PlayableItem(item(id, HttpUrl.of("https://feed.test/$id.mp3")), PlayHandle.Podcast())

    private fun item(id: String, url: HttpUrl?) =
        MediaItem(MediaItemId(id), SourceId("s"), id, publishedAt = null, duration = null, mediaUrl = url)

    private fun phoneFile(): PlayableItem {
        val id = PhoneMediaIds.id(PhoneMediaKind.AUDIO, PhoneMediaIds.keyOf("7", "/music/a.mp3"))
        return PlayableItem(item("file", null).copy(id = id), PlayHandle.Podcast(localPath = "/music/a.mp3"))
    }

    @Test
    fun `songs ask once with the real number, then only the missing ones come down, as sound`() = runTest {
        val rig = Rig(this)
        rig.downloads.download(song("have"), audioOnly = true)
        rig.downloads.requested.clear()
        rig.downloads.setDownloading(MediaItemId("coming"), 1, 10)

        rig.ask(song("have"), song("coming"), song("a"), song("b"), phoneFile().asSong())

        val asked = rig.collections.confirming.value!!
        assertEquals(listOf("a", "b"), asked.items.map { it.item.id.value })
        assertTrue(asked.songsOnly)
        assertEquals(OfflineCount(total = 5, downloaded = 2, inProgress = 1), asked.whole.offline)
        assertNull("songs never bring up the sound or video sheet", rig.episodes.asking.value)
        assertEquals("nothing starts before the yes", emptyList<Any>(), rig.fetched)

        rig.sayYes()

        assertEquals(listOf("a" to true, "b" to true), rig.fetched)
        assertNull(rig.collections.confirming.value)
    }

    @Test
    fun `saying no fetches nothing`() = runTest {
        val rig = Rig(this)
        rig.ask(song("a"))

        rig.collections.dismiss()
        rig.settle()

        assertNull(rig.collections.confirming.value)
        assertEquals(emptyList<Any>(), rig.fetched)
    }

    @Test
    fun `a list with a video in it brings up the one sheet, holding only what is missing`() = runTest {
        val rig = Rig(this)
        rig.downloads.download(episode("have"), audioOnly = false)

        rig.ask(episode("have"), song("a"), video("v"), episode("e"))

        assertNull(rig.collections.confirming.value)
        val sheet = rig.episodes.asking.value!!
        assertEquals(listOf("a", "v", "e"), sheet.items.map { it.item.id.value })
        assertTrue(sheet.offersAChoice)
        assertEquals(WholeList(OfflineCount(total = 4, downloaded = 1, inProgress = 0)), sheet.whole)
    }

    @Test
    fun `a remembered choice is used for the whole list, songs still as their sound`() = runTest {
        val rig = Rig(this)
        rig.prefs.setDownloadChoice(DownloadChoice.Video(720))

        rig.ask(song("a"), video("v"), episode("e"))
        rig.sayYes()

        assertEquals(listOf("a" to true, "v" to false, "e" to false), rig.fetched)
        assertEquals(listOf(null, 720, null), rig.downloads.requestedHeights)
    }

    @Test
    fun `an item in two of the lists is fetched once`() = runTest {
        val rig = Rig(this)
        rig.ask(song("a"), song("b"), song("a"))
        rig.sayYes()

        assertEquals(listOf("a" to true, "b" to true), rig.fetched)
    }

    @Test
    fun `when it is all here it says so and asks nothing, and a phone file counts as here`() = runTest {
        val rig = Rig(this)
        rig.downloads.download(song("a"), audioOnly = true)

        rig.ask(song("a"), phoneFile())

        assertNull(rig.collections.confirming.value)
        assertEquals(
            listOf(CollectionDownloads.NothingToFetch("Road trip", WholeList(OfflineCount(2, 2, 0)))),
            rig.nothing,
        )
    }

    @Test
    fun `something that only plays elsewhere is left out and counted`() = runTest {
        val rig = Rig(this)
        val programme = PlayableItem(
            item("tv", HttpUrl.of("https://www.bbc.co.uk/iplayer/episode/x")),
            PlayHandle.External(HttpUrl.of("https://www.bbc.co.uk/iplayer/episode/x")),
        )

        rig.ask(song("a"), programme)

        assertEquals(listOf("a"), rig.collections.confirming.value!!.items.map { it.item.id.value })
        assertEquals(1, rig.collections.confirming.value!!.whole.offline.cannot)
    }

    @Test
    fun `a list read only part of the way says so in the question`() = runTest {
        val rig = Rig(this)
        rig.collections.ask("Mix", "a test") { onFound ->
            onFound(1)
            CollectionDownloads.Found(listOf(song("a")), whole = false)
        }
        rig.settle()

        assertTrue(rig.collections.confirming.value!!.whole.cutShort)
    }

    @Test
    fun `a list that could not be read at all is not called empty or complete`() = runTest {
        val rig = Rig(this)
        rig.collections.ask("Mix", "a test") { CollectionDownloads.Found(emptyList(), whole = false) }
        rig.collections.ask("Broken", "a test") { error("the database went away") }
        rig.settle()

        assertEquals(listOf("Mix", "Broken"), rig.nothing.map { it.title })
        assertTrue(rig.nothing.all { it.whole.cutShort && it.whole.offline.total == 0 })
    }

    @Test
    fun `reading a long list shows on the strip with its count, and a second tap does not start another`() = runTest {
        val rig = Rig(this)
        val rest = CompletableDeferred<Unit>()
        var reads = 0
        val gather: suspend ((Int) -> Unit) -> CollectionDownloads.Found = { onFound ->
            reads++
            onFound(100)
            rest.await()
            CollectionDownloads.Found(listOf(song("a")))
        }
        rig.collections.ask("Long", "a test", gather)
        rig.collections.ask("Long", "a test", gather)
        rig.settle()

        val shown = rig.operations.running.value.single()
        assertEquals(OperationKind.TASK, shown.kind)
        assertEquals(100, shown.found)
        assertEquals(1, reads)

        rest.complete(Unit)
        rig.settle()
        assertTrue(rig.operations.running.value.isEmpty())
        assertEquals(1, rig.collections.confirming.value!!.items.size)
    }

    @Test
    fun `cancelling the read from the strip asks nothing, and it can be asked for again`() = runTest {
        val rig = Rig(this)
        val never = CompletableDeferred<CollectionDownloads.Found>()
        rig.collections.ask("Long", "a test") { never.await() }
        rig.settle()

        rig.operations.cancel(rig.operations.running.value.single().id)
        rig.settle()

        assertNull(rig.collections.confirming.value)
        assertTrue(rig.nothing.isEmpty())
        rig.collections.ask("Long", "a test", listOf(song("a")))
        rig.settle()
        assertEquals(1, rig.collections.confirming.value!!.items.size)
    }

    @Test
    fun `with a Pi and no place chosen it asks where, and songs sent there go as sound`() = runTest {
        val rig = Rig(this, withHome = true)
        rig.ask(song("a"))

        val sheet = rig.episodes.asking.value!!
        assertFalse(sheet.offersAChoice)
        rig.episodes.start(sheet, setOf(MediaItemId("a")), DownloadChoice.Video(null), DownloadPlace.HOME)
        rig.settle()

        assertEquals(listOf(true), rig.api.started.map { it.audioOnly })
        assertEquals(emptyList<Any>(), rig.fetched)
    }

    @Test
    fun `a place chosen before is used without the sheet`() = runTest {
        val rig = Rig(this, withHome = true)
        rig.prefs.setDownloadPlace(DownloadPlace.HOME)
        rig.ask(song("a"))

        assertTrue(rig.collections.confirming.value!!.goesHome)
        rig.sayYes()

        assertEquals("a", rig.api.started.single().item.itemId)
        assertTrue(rig.api.started.single().audioOnly)
    }

    private fun PlayableItem.asSong() = copy(item = item.copy(contentKind = MediaContentKind.MUSIC))
}
