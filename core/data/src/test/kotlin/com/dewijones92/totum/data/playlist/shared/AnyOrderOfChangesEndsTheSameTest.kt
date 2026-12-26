package com.dewijones92.totum.data.playlist.shared

import com.dewijones92.totum.data.playlist.SharingTestDevice
import com.dewijones92.totum.data.playlist.SharingTestDevice.Companion.episode
import com.dewijones92.totum.data.playlist.TestPi
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlaylistId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Three devices, each with a wrong clock of its own, over a connection that loses, repeats and delays. */
class AnyOrderOfChangesEndsTheSameTest {

    private class World(val random: Random, val bringsBack: Boolean, val crowded: Boolean) {
        val pi = TestPi().apply {
            losesAsk = { random.nextInt(LOSES_ONE_IN) == 0 }
            losesAnswer = { random.nextInt(LOSES_ONE_IN) == 0 }
        }
        val devices = listOf("phone", "tablet", "phone").map { word ->
            val wrong = random.nextLong(-WRONG_BY_MS, WRONG_BY_MS)
            SharingTestDevice(word, pi, clock = { pi.clock + wrong })
        }
        val added = mutableSetOf<String>()
        val removed = mutableSetOf<String>()
        private var made = 0

        suspend fun step() {
            val device = devices.random(random)
            if (crowded && random.nextInt(CROWDED_ONE_IN) == 0) return crowd(device)
            when (val what = random.nextInt(STEPS)) {
                in 0..1 -> device.sync()
                2 -> device.store.create("list ${made++}")
                3 -> if (random.nextInt(4) == 0) pi.restart() else pi.repeatsAnOldAsk()
                else -> device.lists().randomOrNull(random)?.let { change(device, it.id, what) }
            }
        }

        /** The same names and items on several devices, and sharing switched off and on again. */
        private suspend fun crowd(device: SharingTestDevice) {
            when (random.nextInt(5)) {
                0 -> device.store.create("same ${random.nextInt(2)}")
                1 -> device.sharing.recentlyDeleted.first().randomOrNull(random)
                    ?.let { device.sharing.bringBack(it.id) }
                2 -> {
                    device.on.value = false
                    device.sharing.stop()
                    device.on.value = true
                }
                else -> device.lists().randomOrNull(random)?.let { list ->
                    added.randomOrNull(random)?.let { device.store.addItem(list.id, episode(it)) }
                }
            }
        }

        private suspend fun change(device: SharingTestDevice, list: PlaylistId, what: Int) {
            when (what) {
                4 -> delete(device, list)
                5 -> device.store.rename(list, "renamed ${made++}")
                6 -> remove(device, list)
                7 -> insert(device, list)
                else -> add(device, list)
            }
        }

        private fun newItem() = "item ${made++}".also { added += it }

        private suspend fun add(device: SharingTestDevice, list: PlaylistId) {
            device.store.addItem(list, episode(newItem()))
        }

        private suspend fun insert(device: SharingTestDevice, list: PlaylistId) {
            device.store.insertItem(list, episode(newItem()), random.nextInt(device.items(list).size + 1))
        }

        private suspend fun remove(device: SharingTestDevice, list: PlaylistId) {
            val item = device.items(list).randomOrNull(random) ?: return
            device.store.removeItem(list, MediaItemId(item))
            if (bringsBack && random.nextBoolean()) {
                device.store.insertItem(list, episode(item), 0)
            } else {
                removed += item
            }
        }

        private suspend fun delete(device: SharingTestDevice, list: PlaylistId) {
            val items = device.items(list)
            val gone = checkNotNull(device.store.delete(list))
            if (bringsBack && random.nextBoolean()) device.store.restore(gone) else removed += items
        }

        private fun TestPi.repeatsAnOldAsk() {
            val old = heard.filter { it.changes.isNotEmpty() }.randomOrNull(random) ?: return
            book = book.hear(old, clock).book
        }

        suspend fun settle() {
            pi.losesAsk = { false }
            pi.losesAnswer = { false }
            repeat(if (crowded) 4 else 2) { devices.forEach { it.sync() } }
        }

        suspend fun shown(device: SharingTestDevice): List<Pair<String, List<String>>> =
            device.lists().map { it.name to device.items(it.id) }.sortedBy { it.toString() }
    }

    private fun worlds(
        count: Int,
        bringsBack: Boolean,
        crowded: Boolean = false,
        check: suspend World.(seed: Int) -> Unit,
    ) = runBlocking {
        repeat(count) { seed ->
            val world = World(Random(seed), bringsBack, crowded)
            repeat(CHANGES) { world.step() }
            world.settle()
            world.check(seed)
        }
    }

    private suspend fun World.areTheSame(seed: Int) {
        val shown = shown(devices.first())
        devices.drop(1).forEach { assertEquals("seed $seed", shown, shown(it)) }
        assertEquals("seed $seed: nothing waits", 0, devices.sumOf { it.waiting() })
    }

    @Test
    fun `all devices end the same, with every item that nobody removed and none that somebody did`() =
        worlds(WORLDS, bringsBack = false) { seed ->
            areTheSame(seed)
            val items = shown(devices.first()).flatMap { it.second }
            assertEquals("seed $seed: each once", items.size, items.toSet().size)
            assertEquals("seed $seed: lost", emptySet<String>(), added - removed - items.toSet())
            assertEquals("seed $seed: came back", emptySet<String>(), items.toSet() intersect removed)
        }

    @Test
    fun `with removals and deletes undone as well, no item that nobody removed is lost`() =
        worlds(WORLDS, bringsBack = true) { seed ->
            areTheSame(seed)
            val items = shown(devices.first()).flatMap { it.second }.toSet()
            assertEquals("seed $seed: lost", emptySet<String>(), added - removed - items)
        }

    @Test
    fun `with the same names and items on several devices they still end the same, and nothing is lost`() =
        worlds(WORLDS, bringsBack = true, crowded = true) { seed ->
            areTheSame(seed)
            val items = shown(devices.first()).flatMap { it.second }.toSet()
            assertEquals("seed $seed: lost", emptySet<String>(), added - removed - items)
        }

    @Test
    fun `a Pi that goes back to an older file loses no item`() = worlds(WORLDS, bringsBack = false) { seed ->
        val older = pi.book
        repeat(CHANGES) { step() }
        settle()
        pi.book = older
        pi.restart()
        repeat(CHANGES / 2) { step() }
        settle()
        areTheSame(seed)
        val items = shown(devices.first()).flatMap { it.second }.toSet()
        assertEquals("seed $seed: lost", emptySet<String>(), added - removed - items)
    }

    @Test
    fun `six thousand items join in batches, and asking again costs next to nothing`() = runBlocking {
        val pi = TestPi()
        val phone = SharingTestDevice("phone", pi)
        val tablet = SharingTestDevice("tablet", pi)
        val list = phone.store.create("Everything")
        val ids = List(MANY) { "episode $it" }
        ids.forEach { phone.store.addItem(list, episode(it)) }
        phone.sync()
        assertTrue("${pi.asks} asks", pi.asks <= MANY / SharedPlaylistBook.CHANGES_A_BATCH + 3)
        assertTrue(pi.heard.all { it.changes.size <= SharedPlaylistBook.CHANGES_A_BATCH })

        tablet.sync()
        assertEquals(ids, tablet.items(list))
        assertEquals(ids, phone.items(list))

        val number = phone.notes.state().number
        val answer = pi.book.hear(PlaylistAsk(number), pi.clock).news
        val bytes = SharedPlaylistJson.encodeToString(PlaylistNews.serializer(), answer).length
        assertTrue("$bytes characters to say that nothing changed", bytes < 100)
    }

    private companion object {
        const val WORLDS = 150
        const val CHANGES = 60
        const val STEPS = 14
        const val LOSES_ONE_IN = 5
        const val CROWDED_ONE_IN = 4
        const val MANY = 6_000
        const val WRONG_BY_MS = 400L * 24 * 60 * 60 * 1000
    }
}
