package com.dewijones92.totum.database

import android.content.Context
import android.util.Log
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.data.playlist.SharingTestDevice
import com.dewijones92.totum.data.playlist.SharingTestDevice.Companion.episode
import com.dewijones92.totum.data.playlist.TestPi
import com.dewijones92.totum.data.playlist.shared.Does
import com.dewijones92.totum.data.playlist.shared.HeldItem
import com.dewijones92.totum.data.playlist.shared.ListLink
import com.dewijones92.totum.data.playlist.shared.NewChange
import com.dewijones92.totum.data.playlist.shared.PlaylistChange
import com.dewijones92.totum.data.playlist.shared.PlaylistNotes
import com.dewijones92.totum.data.playlist.shared.SharedPlaylistBook
import com.dewijones92.totum.data.playlist.shared.SharedPlaylistJson
import com.dewijones92.totum.data.playlist.shared.SharingState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlaylistId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.system.measureTimeMillis

/** The shared playlists in the real database: moved to its new version, written with the playlists, and fast. */
class SharedPlaylistsStorageTest {

    private companion object {
        const val PHONE = "shared-playlists-phone.db"
        const val TABLET = "shared-playlists-tablet.db"
        const val MANY = 6_000
        const val LONGEST_WRITE_MS = 4_000L
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val open = mutableListOf<TotumDatabase>()
    private val pi = TestPi()

    @After
    fun cleanUp() {
        open.forEach { it.close() }
        listOf(PHONE, TABLET).forEach { context.deleteDatabase(it) }
    }

    private fun open(name: String): TotumDatabase =
        Room.databaseBuilder(context, TotumDatabase::class.java, name)
            .apply { TotumDatabase.MIGRATIONS.forEach { addMigrations(it) } }
            .build()
            .also { open += it }

    private fun TotumDatabase.own() = RoomLocalPlaylistStore(localPlaylistDao())

    private fun TotumDatabase.device(word: String) =
        SharingTestDevice(word, pi, own = own(), notes = RoomPlaylistNotes(this))

    @Test
    fun aDatabaseOfTheVersionBeforeKeepsItsPlaylistsAndCanShareThem() = runBlocking {
        context.deleteDatabase(PHONE)
        open(PHONE).run {
            val road = own().create("Road")
            own().addItem(road, episode("one"))
            own().addItem(road, episode("two"))
            openHelper.writableDatabase.rollBackTo(version = 32)
            close()
        }

        val phone = open(PHONE).device("phone")
        assertEquals(mapOf("Road" to listOf("one", "two")), phone.shows())
        assertEquals(0, phone.waiting())
        phone.sync()
        val tablet = open(TABLET).device("tablet")
        tablet.sync()

        assertEquals(mapOf("Road" to listOf("one", "two")), tablet.shows())
    }

    @Test
    fun whatIsRememberedComesBackAsItWasWritten() = runBlocking {
        val notes = RoomPlaylistNotes(open(PHONE))
        val state = SharingState(joined = true, number = "book-run-7", together = setOf("a"), tellJoined = 2)
        notes.save(state)
        notes.link(ListLink("here", "there", listOf("m1", "m2")))
        val elsewhere = HeldItem("here", "k", "k", listOf("m3"), "phone")
        val unread = HeldItem("here", "new", HeldItem.UNREADABLE, listOf("m6"), "phone")
        notes.hold(listOf(elsewhere, HeldItem("here", "file", "row", listOf("m4"), "phone"), unread))
        notes.queue(
            listOf(
                NewChange(PlaylistChange(Does.ADD, "there", key = "k", mark = "m5"), "k"),
                NewChange(PlaylistChange(Does.REMOVE, "there", key = "k", saw = listOf("m3", "m5"))),
            ),
        )
        notes.renameWaiting("there", "elsewhere")

        assertEquals(state, notes.state())
        assertEquals(state, notes.observeState().first())
        assertEquals(listOf(ListLink("here", "there", listOf("m1", "m2"))), notes.links())
        assertEquals("file", notes.heldAs("here", "row")?.key)
        assertEquals(1, notes.countUnreadable())
        assertEquals(mapOf(MediaItemId("k") to "phone"), notes.observeOnlyOn().first())
        assertEquals("phone", notes.onlyOn("k"))
        assertNull(notes.onlyOn("file"))
        val waits = notes.waitingIn("elsewhere")
        assertEquals(listOf(Does.ADD, Does.REMOVE), waits.map { it.change.does })
        assertEquals(listOf("m3", "m5"), waits.last().change.saw)
        notes.forgetWaiting(listOf(waits.first().seq))
        assertEquals(1, notes.countWaiting())
        notes.clear()
        assertEquals(SharingState(), notes.state())
        assertEquals(0, notes.countWaiting() + notes.links().size + notes.held("here").size)
    }

    @Test
    fun aPlaylistAndWhatIsToldOfItAreWrittenTogetherOrNotAtAll() = runBlocking {
        val database = open(PHONE)
        val notes = RoomPlaylistNotes(database)
        val own = database.own()
        try {
            notes.together {
                val road = own.create("Road")
                notes.queue(listOf(NewChange(PlaylistChange(Does.MAKE, road.value, name = "Road"))))
                error("the app dies here")
            }
            fail("the failure is not swallowed")
        } catch (expected: IllegalStateException) {
            assertEquals("the app dies here", expected.message)
        }

        assertEquals(emptyList<PlaylistId>(), own.lists().map { it.id })
        assertEquals(0, notes.countWaiting())
    }

    @Test
    fun whatStillWantsToAddToAPlaylistDeletedElsewhereAddsNothing() = runBlocking {
        val phone = open(PHONE).device("phone")
        val tablet = open(TABLET).device("tablet")
        val road = phone.store.create("Road")
        phone.store.addItem(road, episode("one"))
        phone.sync()
        tablet.sync()
        tablet.store.delete(tablet.list("Road"))
        tablet.sync()
        phone.sync()

        phone.store.insertItem(road, episode("one"), 0)
        assertFalse(phone.store.addItem(road, episode("two")))

        assertEquals(emptyMap<String, List<String>>(), phone.shows())
        assertEquals(0, phone.waiting())
    }

    @Test
    fun twoDevicesWithTheRealDatabaseEndTheSame() = runBlocking {
        val phone = open(PHONE).device("phone")
        val tablet = open(TABLET).device("tablet")
        val road = phone.store.create("Road")
        phone.store.addItem(road, episode("one"))
        val other = tablet.store.create("road")
        tablet.store.addItem(other, episode("two"))
        phone.sync()
        tablet.sync()
        phone.sync()
        assertEquals(listOf("one", "two"), phone.items(road).sorted())

        tablet.store.insertItem(other, episode("first"), 0)
        phone.store.removeItem(road, MediaItemId("one"))
        tablet.sync()
        phone.sync()
        tablet.sync()

        assertEquals(listOf("first", "two"), phone.items(road))
        assertEquals(phone.shows().values.toList(), tablet.shows().values.toList())
        val gone = checkNotNull(phone.store.delete(road))
        phone.sync()
        tablet.sync()
        assertTrue(tablet.shows().isEmpty())
        phone.store.restore(gone)
        phone.sync()
        tablet.sync()
        assertEquals(listOf("first", "two"), tablet.items(tablet.lists().single().id))
    }

    /** Playback saves its place every few seconds in this database, so no single write may hold it for long. */
    @Test
    fun aFirstJoinOfThousandsOfItemsNeverHoldsTheDatabaseForLong() = runBlocking {
        val from = open(PHONE)
        val long = from.own().create("Long")
        RoomPlaylistNotes(from).together { repeat(MANY) { from.own().addItem(long, episode("item $it")) } }
        val phoneNotes = Timed(RoomPlaylistNotes(from))
        val phone = SharingTestDevice("phone", pi, own = from.own(), notes = phoneNotes)
        val said = measureTimeMillis { phone.sync() }
        val to = open(TABLET)
        val tabletNotes = Timed(RoomPlaylistNotes(to))
        val tablet = SharingTestDevice("tablet", pi, own = to.own(), notes = tabletNotes)
        val heard = measureTimeMillis { tablet.sync() }

        val file = SharedPlaylistJson.encodeToString(SharedPlaylistBook.serializer(), pi.book).length
        Log.i(
            "SharedPlaylists",
            "$MANY items: said in $said ms (longest write ${phoneNotes.longest()} ms of ${phoneNotes.writes.size}), " +
                "heard in $heard ms (longest write ${tabletNotes.longest()} ms of ${tabletNotes.writes.size}); " +
                "the Pi's file is $file characters and was written ${pi.heard.count { it.changes.isNotEmpty() }} times",
        )
        assertEquals((0 until MANY).map { "item $it" }, tablet.items(tablet.lists().single().id))
        assertTrue("said: ${phoneNotes.writes}", phoneNotes.longest() < LONGEST_WRITE_MS)
        assertTrue("heard: ${tabletNotes.writes}", tabletNotes.longest() < LONGEST_WRITE_MS)
    }

    private class Timed(private val inner: RoomPlaylistNotes) : PlaylistNotes by inner {
        val writes = mutableListOf<Long>()

        fun longest() = writes.maxOrNull() ?: 0

        override suspend fun <T> together(work: suspend () -> T): T {
            val began = System.nanoTime()
            return inner.together(work).also { writes += (System.nanoTime() - began) / 1_000_000 }
        }
    }
}
