package com.dewijones92.totum.data.playlist.shared

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.playlist.SharingTestDevice
import com.dewijones92.totum.data.playlist.SharingTestDevice.Companion.episode
import com.dewijones92.totum.data.playlist.TestPi
import com.dewijones92.totum.data.playlist.addAll
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.playlist.fake.InMemoryPlaylistNotes
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistsAreTheSameEverywhereTest {

    private val pi = TestPi()
    private val phone = SharingTestDevice("phone", pi)
    private val tablet = SharingTestDevice("tablet", pi)

    private suspend fun SharingTestDevice.has(name: String, vararg ids: String): PlaylistId =
        store.create(name).also { list -> store.addAll(list, name, ids.map(::episode)) }

    private suspend fun bothSync(times: Int = 2) = repeat(times) {
        phone.sync()
        tablet.sync()
    }

    private suspend fun sameEverywhere(expected: Map<String, List<String>>) {
        assertEquals(expected, phone.shows())
        assertEquals(expected, tablet.shows())
        assertEquals(0, phone.waiting() + tablet.waiting())
    }

    @Test
    fun `the first join makes one list of two with the same name, each item once, and loses nothing`() = runTest {
        phone.has("Road trip", "a", "b", "c")
        phone.has("Only on the phone", "p")
        tablet.has(" road TRIP", "b", "d")
        tablet.has("Only on the tablet", "t")

        bothSync()

        sameEverywhere(
            mapOf(
                "Road trip" to listOf("a", "b", "c", "d"),
                "Only on the phone" to listOf("p"),
                "Only on the tablet" to listOf("t"),
            ),
        )
        assertEquals("said once, on the device whose list joined", 1, tablet.sharing.joinedToTell.first())
        tablet.sharing.toldJoined()
        assertEquals(0, tablet.sharing.joinedToTell.first())
    }

    @Test
    fun `a device that joined before there was anything to share says nothing twice`() = runTest {
        phone.sync()
        pi.restart()
        phone.has("Mix", "a", "b")
        phone.sync()
        assertEquals("the list and its two items", 3, pi.heard.sumOf { it.changes.size })

        tablet.sync()
        tablet.store.delete(tablet.list("Mix"))
        bothSync()

        sameEverywhere(emptyMap())
    }

    @Test
    fun `two lists of one name on one device stay two`() = runTest {
        phone.has("Mix", "a")
        phone.has("Mix", "b")
        tablet.has("Mix", "c")
        phone.sync()
        tablet.sync()
        phone.sync()

        val held = phone.lists().map { phone.items(it.id).toSet() }.toSet()
        assertEquals(2, held.size)
        assertEquals(setOf("a", "b", "c"), held.flatten().toSet())
        assertEquals(held, tablet.lists().map { tablet.items(it.id).toSet() }.toSet())
    }

    @Test
    fun `changes made on both while apart all survive`() = runTest {
        val list = phone.has("Mix", "a", "b", "c")
        bothSync()
        val onTablet = tablet.list("Mix")

        phone.store.addItem(list, episode("p1"))
        phone.store.addItem(list, episode("p2"))
        phone.store.removeItem(list, MediaItemId("b"))
        tablet.store.addItem(onTablet, episode("t1"))
        tablet.store.addItem(onTablet, episode("t2"))
        tablet.store.rename(onTablet, "Mixed")
        bothSync()

        sameEverywhere(mapOf("Mixed" to listOf("a", "c", "p1", "p2", "t1", "t2")))
    }

    @Test
    fun `a remove takes away only what its device had seen`() = runTest {
        val list = phone.has("Mix", "a", "b")
        bothSync()
        val onTablet = tablet.list("Mix")

        phone.store.removeItem(list, MediaItemId("b"))
        tablet.store.removeItem(onTablet, MediaItemId("b"))
        tablet.store.addItem(onTablet, episode("b"))
        bothSync()

        sameEverywhere(mapOf("Mix" to listOf("a", "b")))
    }

    @Test
    fun `an add taken back before it was sent hides nothing that another device adds`() = runTest {
        val list = phone.has("Mix", "a")
        bothSync()
        tablet.store.addItem(tablet.list("Mix"), episode("before"))
        tablet.sync()
        listOf("before", "after").forEach {
            phone.store.addItem(list, episode(it))
            phone.store.removeItem(list, MediaItemId(it))
        }
        phone.sync()
        assertEquals(listOf("a", "before"), phone.items(list))

        tablet.store.addItem(tablet.list("Mix"), episode("after"))
        tablet.sync()
        bothSync()
        sameEverywhere(mapOf("Mix" to listOf("a", "before", "after")))
    }

    @Test
    fun `an add and a delete in one go hide nothing that another device added`() = runTest {
        val list = phone.has("Mix", "a")
        bothSync()
        tablet.store.addItem(tablet.list("Mix"), episode("x"))
        tablet.sync()
        phone.store.addItem(list, episode("x"))
        phone.store.delete(list)
        bothSync()
        sameEverywhere(mapOf("Mix" to listOf("x")))
    }

    @Test
    fun `one item added to two playlists on two devices is in both`() = runTest {
        phone.has("Mix", "a")
        phone.has("Other", "b")
        bothSync()
        tablet.store.addItem(tablet.list("Other"), episode("x"))
        tablet.sync()
        phone.store.addItem(phone.list("Mix"), episode("x"))
        bothSync()
        sameEverywhere(mapOf("Mix" to listOf("a", "x"), "Other" to listOf("b", "x")))
    }

    @Test
    fun `a deleted playlist goes everywhere, and comes back with only what was added meanwhile`() = runTest {
        val list = phone.has("Mix", "a", "b")
        phone.has("Gone", "x")
        bothSync()

        phone.store.delete(list)
        phone.store.delete(phone.list("Gone"))
        tablet.store.addItem(tablet.list("Mix"), episode("new"))
        bothSync()

        sameEverywhere(mapOf("Mix" to listOf("new")))
        assertTrue(phone.sharing.recentlyDeleted.first().any { it.name == "Gone" && it.by == "phone" })
    }

    @Test
    fun `the same when the add reaches the Pi before the delete`() = runTest {
        phone.has("Mix", "a", "b")
        bothSync()

        phone.store.delete(phone.list("Mix"))
        tablet.store.addItem(tablet.list("Mix"), episode("new"))
        tablet.sync()
        bothSync()

        sameEverywhere(mapOf("Mix" to listOf("new")))
    }

    @Test
    fun `undo of a remove and of a delete puts all back in place, everywhere`() = runTest {
        val list = phone.has("Mix", "a", "b", "c")
        bothSync()
        phone.store.removeItem(list, MediaItemId("b"))
        bothSync()
        phone.store.insertItem(list, episode("b"), 1)
        bothSync()
        sameEverywhere(mapOf("Mix" to listOf("a", "b", "c")))

        val removed = checkNotNull(phone.store.delete(list))
        bothSync()
        sameEverywhere(emptyMap())
        phone.store.restore(removed)
        bothSync()
        sameEverywhere(mapOf("Mix" to listOf("a", "b", "c")))
        assertEquals(emptyList<DeletedPlaylist>(), tablet.sharing.recentlyDeleted.first())
    }

    @Test
    fun `an undo before anything was sent leaves everything as it was`() = runTest {
        val list = phone.has("Mix", "a", "b", "c")
        bothSync()
        phone.store.removeItem(list, MediaItemId("a"))
        phone.store.insertItem(list, episode("a"), 0)
        phone.store.restore(checkNotNull(phone.store.delete(list)))
        bothSync()

        sameEverywhere(mapOf("Mix" to listOf("a", "b", "c")))
    }

    @Test
    fun `bring back works on another device than the one that deleted`() = runTest {
        phone.has("Mix", "a", "b")
        bothSync()
        tablet.store.delete(tablet.list("Mix"))
        bothSync()

        val gone = phone.sharing.recentlyDeleted.first().single()
        assertEquals("Mix, 2 items, tablet", "${gone.name}, ${gone.items} items, ${gone.by}")
        phone.sharing.bringBack(gone.id)
        bothSync()

        sameEverywhere(mapOf("Mix" to listOf("a", "b")))
        assertEquals(emptyList<DeletedPlaylist>(), tablet.sharing.recentlyDeleted.first())
    }

    @Test
    fun `a playlist brought back stays apart from a newer one of its name`() = runTest {
        phone.has("Party", "old")
        bothSync()
        val first = tablet.list("Party")
        phone.on.value = false
        phone.sharing.stop()
        tablet.store.delete(first)
        tablet.has("Party", "new")
        tablet.sync()
        phone.on.value = true
        bothSync()
        sameEverywhere(mapOf("Party" to listOf("new", "old")))

        tablet.sharing.bringBack(first.value)
        bothSync()
        val back = tablet.lists().map { it.id }.single { it == first }
        tablet.store.addItem(back, episode("later"))
        bothSync()
        suspend fun bothStayTwo() = listOf(tablet, phone).forEach { device ->
            val lists = device.lists().map { device.items(it.id) }
            assertEquals(device.word, 2, lists.size)
            assertEquals(device.word, setOf(listOf("new", "old"), listOf("old", "later")), lists.toSet())
        }
        bothStayTwo()

        val newer = phone.lists().map { it.id }.single { phone.items(it) == listOf("new", "old") }
        phone.store.restore(checkNotNull(phone.store.delete(newer)))
        bothSync()
        bothStayTwo()
    }

    @Test
    fun `a list made on both while apart becomes one, but a second one made on purpose stays`() = runTest {
        phone.has("First", "a")
        bothSync()
        phone.has("Party", "p")
        tablet.has("Party", "t")
        bothSync()
        sameEverywhere(mapOf("First" to listOf("a"), "Party" to listOf("p", "t")))

        phone.has("Party", "again")
        bothSync()
        assertEquals(2, tablet.lists().count { it.name == "Party" })
    }

    @Test
    fun `the generated playlist stays on its device`() = runTest {
        phone.store.ensure(SharingTestDevice.NOT_SHARED, "For you")
        phone.store.addItem(SharingTestDevice.NOT_SHARED, episode("x"))
        phone.has("Mix", "a")
        bothSync()

        assertEquals(listOf("Mix"), tablet.lists().map { it.name })
        assertEquals(listOf("x"), phone.items(SharingTestDevice.NOT_SHARED))
    }

    @Test
    fun `a list with a fixed id joins the same one elsewhere`() = runTest {
        listOf(phone to "a", tablet to "b").forEach { (device, id) ->
            device.store.ensure(PlaylistId("starred"), "⭐ Starred")
            device.store.addItem(PlaylistId("starred"), episode(id))
        }
        bothSync()

        sameEverywhere(mapOf("⭐ Starred" to listOf("a", "b")))
        assertEquals("starred", tablet.list("⭐ Starred").value)
    }

    @Test
    fun `a file of one device is told to the others without its path`() = runTest {
        val path = "/storage/emulated/0/Music/secret folder/song.mp3"
        val song = episode("x").let {
            val id = PhoneMediaIds.id(PhoneMediaKind.AUDIO, PhoneMediaIds.keyOf("7", path))
            it.copy(item = it.item.copy(id = id, mediaUrl = null), handle = PlayHandle.Podcast(localPath = path))
        }
        val list = phone.has("Mix", "a")
        phone.store.addItem(list, song)
        bothSync()

        assertEquals("the phone keeps its own row", listOf("a", song.item.id.value), phone.items(list))
        val there = tablet.items(list)
        assertEquals(2, there.size)
        assertTrue(there[1], there[1].startsWith("home-file:audio:"))
        assertEquals(mapOf(MediaItemId(there[1]) to "phone"), tablet.sharing.onlyOn.first())
        assertEquals(emptyMap<MediaItemId, String>(), phone.sharing.onlyOn.first())
        val wire = pi.heard.joinToString { SharedPlaylistJson.encodeToString(PlaylistAsk.serializer(), it) }
        assertFalse(wire.contains("secret") || wire.contains("phone:audio") || wire.contains("/storage"))

        phone.store.removeItem(list, song.item.id)
        bothSync()
        assertEquals(listOf("a"), tablet.items(list))
    }

    @Test
    fun `a karaoke song is told to the others by its id, and never with an address of its page`() = runTest {
        val song = requireNotNull(KaraokeSongId.parse("made-up-song"))
        val list = phone.has("Party", "a")
        val item = episode("x").item.copy(
            id = KaraokeIds.id(song),
            mediaUrl = HttpUrl.of("https://songs.example/secret/film.mp4"),
            sourceUrl = HttpUrl.of("https://songs.example/secret"),
        )
        phone.store.addItem(list, PlayableItem(item, PlayHandle.Karaoke(song)))
        bothSync()

        assertEquals(listOf("a", "karaoke:made-up-song"), tablet.items(list))
        val wire = pi.heard.joinToString { SharedPlaylistJson.encodeToString(PlaylistAsk.serializer(), it) }
        assertFalse(wire, wire.contains("songs.example"))
    }

    @Test
    fun `a restore undoes no delete that another device made since`() = runTest {
        val list = phone.has("Mix", "a", "b")
        phone.has("Old", "x")
        bothSync()
        phone.store.removeItem(list, MediaItemId("b"))
        phone.store.delete(phone.list("Old"))
        bothSync()

        tablet.store.fromABackup {
            tablet.store.addItem(tablet.list("Mix"), episode("b"))
            tablet.store.addItem(tablet.list("Mix"), episode("never seen"))
            tablet.has("Old", "x")
        }
        bothSync()
        sameEverywhere(mapOf("Mix" to listOf("a", "never seen")))

        val newPhone = SharingTestDevice("phone", pi)
        newPhone.store.fromABackup {
            newPhone.has("Mix", "a", "b")
            newPhone.has("Old", "x")
            newPhone.has("Never shared", "y")
        }
        newPhone.sync()
        assertEquals(
            mapOf("Mix" to listOf("a", "never seen"), "Never shared" to listOf("y")),
            newPhone.shows(),
        )
    }

    @Test
    fun `a restore while the Pi answers loses nothing of a playlist that another device has too`() = runTest {
        tablet.has("Road", "t")
        tablet.sync()
        val answered = CompletableDeferred<Unit>()
        phone.api = object : PlaylistSyncApi {
            override suspend fun sync(ask: PlaylistAsk) = pi.sync(ask).also { if (!ask.peek) answered.await() }
        }
        launch { phone.sync() }
        runCurrent()
        launch {
            phone.store.fromABackup {
                val road = phone.lists().firstOrNull { it.name == "Road" }?.id ?: phone.store.create("Road")
                phone.store.addItem(road, episode("a"))
                answered.complete(Unit)
                yield()
                phone.store.addItem(road, episode("b"))
            }
        }
        runCurrent()
        answered.complete(Unit)
        advanceUntilIdle()

        bothSync()
        sameEverywhere(mapOf("Road" to listOf("t", "a", "b")))
    }

    @Test
    fun `an answer that never came does nothing twice`() = runTest {
        val list = phone.has("Mix", "a", "b")
        bothSync()
        pi.losesAnswer = { true }
        phone.store.removeItem(list, MediaItemId("a"))
        phone.store.addItem(list, episode("c"))
        phone.sync()
        assertEquals(2, phone.waiting())
        phone.store.removeItem(list, MediaItemId("c"))
        val before = pi.book.at
        phone.sync()
        assertEquals("the same batch is not done again", before, pi.book.at)

        pi.losesAnswer = { false }
        bothSync()
        sameEverywhere(mapOf("Mix" to listOf("b")))
    }

    @Test
    fun `what others removed before a lost first answer was asked for again goes here too`() = runTest {
        tablet.has("Party", "t")
        tablet.sync()
        phone.has("Party", "p")
        phone.has("Mix", "a", "b")
        pi.losesAnswer = { pi.heard.last().changes.isNotEmpty() }
        phone.sync()
        pi.losesAnswer = { false }
        tablet.sync()
        tablet.store.delete(tablet.list("Party"))
        tablet.store.removeItem(tablet.list("Mix"), MediaItemId("a"))
        tablet.sync()
        bothSync()
        sameEverywhere(mapOf("Mix" to listOf("b")))
    }

    @Test
    fun `a Pi put back to an older file loses nothing and is told everything again`() = runTest {
        val list = phone.has("Mix", "a", "b")
        bothSync()
        val older = pi.book
        phone.store.addItem(list, episode("c"))
        phone.store.addItem(list, episode("d"))
        tablet.has("New", "n")
        bothSync()

        pi.book = older
        pi.restart()
        bothSync(times = 3)
        sameEverywhere(mapOf("Mix" to listOf("a", "b", "c", "d"), "New" to listOf("n")))

        pi.book = SharedPlaylistBook.empty("another", "r")
        bothSync(times = 3)
        assertEquals(phone.shows().mapValues { it.value.toSet() }, tablet.shows().mapValues { it.value.toSet() })
        assertEquals(setOf("a", "b", "c", "d"), phone.shows()["Mix"]?.toSet())
    }

    @Test
    fun `a device away longer than removals are kept brings nothing back`() = runTest {
        val list = phone.has("Mix", "a", "b", "c")
        phone.has("Gone", "x")
        bothSync()
        tablet.store.addItem(tablet.list("Mix"), episode("waited"))
        phone.store.removeItem(list, MediaItemId("b"))
        phone.store.delete(phone.list("Gone"))
        phone.sync()
        pi.clock += SharedPlaylistBook.KEEP_MS + 1
        phone.store.addItem(list, episode("later"))
        phone.sync()
        assertTrue("the removals are forgotten", pi.book.deleted.isEmpty() && pi.book.forgottenUpTo > 0)

        bothSync()
        sameEverywhere(mapOf("Mix" to listOf("a", "c", "later", "waited")))
    }

    @Test
    fun `an older Pi changes nothing here, and the changes wait for a newer one`() = runTest {
        pi.refusing = TestPi.TOO_OLD
        phone.has("Mix", "a")
        phone.sync()
        assertEquals(mapOf("Mix" to listOf("a")), phone.shows())
        assertEquals(SharingSign.NotNow(0, null, piTooOld = true), phone.sharing.sign.first())

        pi.refusing = null
        bothSync()
        sameEverywhere(mapOf("Mix" to listOf("a")))
        assertTrue(phone.sharing.sign.first() is SharingSign.Same)
    }

    @Test
    fun `the sign says why not`() = runTest {
        phone.has("Mix", "a")
        phone.sync()
        pi.refusing = TestPi.LOST
        phone.has("Next", "b")
        phone.sync()
        val sign = phone.sharing.sign.first()
        assertTrue("$sign", sign is SharingSign.NotNow && sign.waiting == 2 && !sign.piTooOld)

        pi.refusing = HomeAnswer.No(HomePiCall.NOT_SIGNED_IN)
        phone.sync()
        assertEquals(SharingSign.NotSignedIn, phone.sharing.sign.first())
        phone.api = null
        phone.sync()
        assertEquals(SharingSign.NoHomeServer, phone.sharing.sign.first())
    }

    @Test
    fun `a change this Pi does not know is kept, and the rest is taken`() = runTest {
        val list = phone.has("Mix", "a")
        bothSync()
        phone.notes.queue(listOf(NewChange(PlaylistChange("shuffle", list.value))))
        phone.store.addItem(list, episode("b"))
        phone.sync()
        tablet.sync()

        assertEquals(listOf("a", "b"), tablet.items(tablet.list("Mix")))
        assertEquals("shuffle", phone.notes.waiting(10).single().change.does)
        assertEquals(SharingSign.NotNow(1, phone.notes.state().heardAtMs, true), phone.sharing.sign.first())
    }

    @Test
    fun `a field that a newer app sends comes out of an older Pi as it went in`() = runTest {
        val body = """{"itemId":"n","sourceId":"s","title":"N","contentKind":"STANDARD","playbackType":"PODCAST",""" +
            """"fromTheFuture":{"a":1}}"""
        val item = SharedPlaylistJson.parseToJsonElement(body) as JsonObject
        pi.sync(
            PlaylistAsk(
                batch = "b",
                changes = listOf(
                    PlaylistChange(Does.MAKE, "l", mark = "m", name = "L", createdAtMs = 1),
                    PlaylistChange(Does.ADD, "l", key = "n", mark = "m2", item = item),
                ),
            ),
        )
        val news = (pi.sync(PlaylistAsk()) as HomeAnswer.Ok).value
        assertEquals(item, news.lists.single().items.single().item)
    }

    private val aHologram = JsonPrimitive("HOLOGRAM")

    private suspend fun someoneAddsAHologram(list: PlaylistId) {
        val body = JsonObject(checkNotNull(episode("holo").sharedForm()).item + ("playbackType" to aHologram))
        val add = PlaylistChange(Does.ADD, list.value, key = "holo", mark = "of-a-newer-app", item = body)
        pi.sync(PlaylistAsk(batch = "newer", changes = listOf(add)))
    }

    private fun readsHolograms(body: JsonObject): PlayableItem? =
        if (body["playbackType"] == aHologram) {
            JsonObject(body + ("playbackType" to JsonPrimitive("PODCAST"))).toSharedPlayable()
        } else {
            body.toSharedPlayable()
        }

    private suspend fun SharingTestDevice.asksForASync(): Int {
        val before = pi.asks
        sync()
        return pi.asks - before
    }

    @Test
    fun `an item only a newer app can read is passed over, and comes when the app is updated`() = runTest {
        tablet.has("Mix", "a")
        tablet.sync()
        val list = tablet.list("Mix")
        someoneAddsAHologram(list)
        val many = (1..1_100).map { "n$it" }
        tablet.store.addAll(list, "Mix", many.map(::episode))
        tablet.sync()
        val own = InMemoryLocalPlaylistStore("kept-")
        val notes = InMemoryPlaylistNotes()
        val old = SharingTestDevice("phone", pi, own = own, notes = notes, app = "1")

        assertEquals("whether the Pi knows the call, and three pages", 4, old.asksForASync())
        assertEquals(listOf("a") + many, old.items(list))
        assertEquals(1, old.sharing.unreadable.first())
        assertTrue(old.sharing.sign.first() is SharingSign.Same)

        tablet.store.removeItem(list, MediaItemId("n7"))
        tablet.sync()
        assertEquals("nothing is asked for again", 1, old.asksForASync())
        assertEquals(listOf("a") + (many - "n7"), old.items(list))

        val updated = SharingTestDevice("phone", pi, own = own, notes = notes, app = "2", read = ::readsHolograms)
        assertEquals("the three pages once more", 3, updated.asksForASync())
        assertEquals(listOf("a", "holo") + (many - "n7"), updated.items(list))
        assertEquals(0, updated.sharing.unreadable.first())
        assertEquals(1, updated.asksForASync())
    }

    @Test
    fun `a playlist with an item this app cannot read is deleted whole`() = runTest {
        phone.has("Mix", "a")
        bothSync()
        someoneAddsAHologram(phone.list("Mix"))
        bothSync()

        phone.store.delete(phone.list("Mix"))
        bothSync()

        sameEverywhere(emptyMap())
        assertEquals(0, phone.sharing.unreadable.first() + tablet.sharing.unreadable.first())
        assertEquals(2, tablet.sharing.recentlyDeleted.first().single().items)
    }

    @Test
    fun `what was removed elsewhere goes here too when all is asked for again`() = runTest {
        val own = InMemoryLocalPlaylistStore("lost-")
        val forgetful = SharingTestDevice("phone", pi, own = own)
        val list = tablet.has("Mix", "a", "b", "c")
        tablet.has("Gone", "x")
        tablet.sync()
        forgetful.sync()
        own.removeItem(list, MediaItemId("b"))
        forgetful.notes.drop(list.value, listOf("b"))
        // So many between the same two that the Pi gives all a new place, and sends what is known here without a body.
        repeat(25) { tablet.store.insertItem(list, episode("between $it"), 1) }
        tablet.sync()
        forgetful.sync()
        assertTrue("one was left out that is not here", forgetful.notes.state().fromTheStart)

        tablet.store.removeItem(list, MediaItemId("c"))
        tablet.store.delete(tablet.list("Gone"))
        tablet.sync()
        forgetful.sync()

        assertEquals(tablet.shows(), forgetful.shows())
        assertTrue("b" in forgetful.items(list) && "c" !in forgetful.items(list))
        assertEquals(1, forgetful.asksForASync())
    }

    @Test
    fun `off stops every call and leaves every playlist, and on again joins`() = runTest {
        phone.has("Mix", "a")
        bothSync()
        val asks = pi.asks
        tablet.on.value = false
        tablet.sharing.stop()
        tablet.store.addItem(tablet.list("Mix"), episode("alone"))
        tablet.sync()
        tablet.sharing.heardOfNumber("another-number-9")
        assertEquals("nothing was asked", asks, pi.asks)
        assertEquals(mapOf("Mix" to listOf("a", "alone")), tablet.shows())
        assertEquals(SharingSign.Off, tablet.sharing.sign.first())

        tablet.on.value = true
        bothSync()
        sameEverywhere(mapOf("Mix" to listOf("a", "alone")))
    }

    @Test
    fun `no copy, no join`() = runTest {
        val careful = SharingTestDevice("phone", pi, keepCopy = { error("the disk is full") })
        careful.store.create("Mix")
        careful.sync()
        assertFalse(careful.notes.state().joined)
        assertEquals(SharingSign.NoCopy, careful.sharing.sign.first())
        assertEquals("only whether the Pi knows the route was asked", listOf(PlaylistAsk(peek = true)), pi.heard)
    }

    @Test
    fun `the number in another answer is worth a call only when it is another number`() = runTest {
        phone.has("Mix", "a")
        phone.sync()
        val asks = pi.asks
        phone.sharing.heardOfNumber(pi.book.number)
        phone.sharing.heardOfNumber(null)
        assertEquals(asks, pi.asks)
        tablet.sync()
        tablet.has("New", "n")
        tablet.sync()
        phone.sharing.heardOfNumber(pi.book.number)
        assertEquals(setOf("Mix", "New"), phone.shows().keys)
    }

    @Test
    fun `one number is asked about once, even when the call for it fails`() = runTest {
        phone.sync()
        tablet.has("New", "n")
        tablet.sync()
        val number = pi.book.number
        val before = pi.asks
        pi.losesAsk = { true }

        repeat(5) { phone.sharing.heardOfNumber(number) }

        assertEquals(before + 1, pi.asks)
        pi.losesAsk = { false }
        phone.sync()
        assertEquals(setOf("New"), phone.shows().keys)
    }
}
