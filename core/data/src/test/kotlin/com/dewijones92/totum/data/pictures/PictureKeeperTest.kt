package com.dewijones92.totum.data.pictures

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class PictureKeeperTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val dir by lazy { File(folder.root, "pictures") }
    private val store by lazy { SavedPictures(dir) }

    private val wifi = PictureNetwork(online = true, metered = false, mobileAllowed = true)
    private val mobile = PictureNetwork(online = true, metered = true, mobileAllowed = true)
    private val none = PictureNetwork(online = false, metered = false, mobileAllowed = true)

    private val asked = mutableListOf<String>()
    private var answer: suspend (String) -> PictureAnswer = { PictureAnswer.Got(byteArrayOf(1, 2, 3)) }
    private var holding: String? = null
    private var meteredNow = false
    private val cached = mutableMapOf<String, ByteArray>()

    private val needs = MutableStateFlow<List<NeededPicture>>(emptyList())
    private val network = MutableStateFlow(wifi)

    private fun url(name: String) = "https://pictures.example/$name.jpg"

    private fun need(name: String, place: Int? = null, downloadedAt: Long = 0) =
        NeededPicture(url(name), place, downloadedAt)

    private fun TestScope.keeper(limits: PictureLimits = PictureLimits(freshForMs = 0)): PictureKeeper {
        val keeper = PictureKeeper(
            store = store,
            source = { url, _ ->
                asked += url
                answer(url)
            },
            failuresFile = File(dir, "failed-links.tsv"),
            prepared = { bytes -> bytes.takeIf { it.isNotEmpty() } },
            alreadyHeld = { cached[it] },
            holdOff = { holding },
            meteredNow = { meteredNow },
            limits = limits,
            now = { testScheduler.currentTime + START_MS },
        )
        backgroundScope.launch { keeper.keepUp(needs, network) }
        runCurrent()
        return keeper
    }

    @Test
    fun `a finished download's picture is saved with it`() = runTest {
        keeper()
        needs.value = listOf(need("one"))
        runCurrent()

        assertNotNull(store.find(url("one")))
    }

    @Test
    fun `a picture many episodes share is fetched and stored once and goes with its last user`() = runTest {
        needs.value = listOf(need("show"), need("show", place = 3), need("show"))
        keeper()
        assertEquals(listOf(url("show")), asked)
        assertEquals(1, store.usage.value.count)

        needs.value = listOf(need("show"))
        advanceTimeBy(HOUR_MS)
        assertNotNull("one episode still needs it", store.find(url("show")))

        needs.value = emptyList()
        advanceTimeBy(HOUR_MS)
        assertNull("nothing needs it any more", store.find(url("show")))
        assertEquals(PictureUsage(0, 0), store.usage.value)
    }

    @Test
    fun `a delete that is undone keeps its picture`() = runTest {
        needs.value = listOf(need("one"))
        keeper()

        needs.value = emptyList()
        advanceTimeBy(60_000)
        needs.value = listOf(need("one"))
        advanceTimeBy(HOUR_MS)

        assertNotNull(store.find(url("one")))
        assertEquals("it was not fetched again", 1, asked.size)
    }

    @Test
    fun `next in the queue comes first and then the newest download`() = runTest {
        val old = need("old", downloadedAt = 1)
        val new = need("new", downloadedAt = 9)
        needs.value = listOf(old, new, need("second", 1), need("next", 0))
        keeper()

        assertEquals(listOf("next", "second", "new", "old").map(::url), asked)
    }

    @Test
    fun `never more than two at once and one on mobile data`() = runTest {
        val gates = mutableListOf<CompletableDeferred<Unit>>()
        answer = {
            CompletableDeferred<Unit>().also { gates += it }.await()
            PictureAnswer.Got(byteArrayOf(1))
        }
        needs.value = (0..5).map { need("p$it", place = it) }
        keeper()
        assertEquals(2, asked.size)

        network.value = mobile
        gates.toList().forEach { it.complete(Unit) }
        runCurrent()
        assertEquals("one more, on mobile data", 3, asked.size)
    }

    @Test
    fun `mobile data fetches the next in the queue and what was just downloaded and Wi-Fi the rest`() = runTest {
        network.value = mobile
        needs.value = listOf(need("next", 0), need("later", 1), need("old"), need("fresh", downloadedAt = START_MS))
        keeper(PictureLimits(nextOnMobileData = 1, freshForMs = HOUR_MS))
        assertEquals(setOf("next", "fresh").map(::url).toSet(), asked.toSet())

        network.value = wifi
        runCurrent()
        assertEquals(4, asked.size)
    }

    @Test
    fun `nothing is fetched on mobile data that the settings do not allow`() = runTest {
        network.value = mobile.copy(mobileAllowed = false)
        needs.value = listOf(need("next", 0))
        val keeper = keeper()

        assertEquals(emptyList<String>(), asked)
        assertTrue(keeper.diagnostics().getValue("pictures.downloadedItems").contains("1 wait for Wi-Fi"))
    }

    @Test
    fun `a phone that has just left Wi-Fi fetches nothing on the old word that it is there`() = runTest {
        meteredNow = true
        needs.value = (0 until 10).map { need("p$it", place = it) }
        val keeper = keeper()
        assertEquals(emptyList<String>(), asked)
        assertTrue(keeper.diagnostics().toString(), "just left Wi-Fi" in keeper.diagnostics().toString())

        network.value = mobile.copy(mobileAllowed = false)
        advanceTimeBy(HOUR_MS)
        assertEquals(emptyList<String>(), asked)

        meteredNow = false
        network.value = wifi
        runCurrent()
        assertEquals(10, asked.size)
    }

    @Test
    fun `a picture too big for mobile data waits for Wi-Fi`() = runTest {
        network.value = mobile
        answer = {
            if (network.value.metered) {
                PictureAnswer.No(PictureProblem.TOO_BIG)
            } else {
                PictureAnswer.Got(byteArrayOf(1))
            }
        }
        needs.value = listOf(need("next", 0))
        keeper()
        advanceTimeBy(HOUR_MS)
        assertEquals("asked once on mobile data", 1, asked.size)

        network.value = wifi
        runCurrent()
        assertNotNull(store.find(url("next")))
    }

    @Test
    fun `a new process goes on with what is still missing`() = runTest {
        store.save(PictureLink(url("done")), byteArrayOf(1))
        needs.value = listOf(need("done", 0), need("missing", 1))
        keeper()

        assertEquals(listOf(url("missing")), asked)
    }

    @Test
    fun `a link that says it is gone is never asked again and not after a restart either`() = runTest {
        answer = { PictureAnswer.No(PictureProblem.GONE) }
        needs.value = listOf(need("gone", 0))
        val first = keeper()
        network.value = none
        advanceTimeBy(HOUR_MS)
        network.value = wifi
        advanceTimeBy(100 * HOUR_MS)
        keeper()

        assertEquals(1, asked.size)
        assertTrue(first.diagnostics().getValue("pictures.downloadedItems").contains("the picture is gone"))
    }

    @Test
    fun `a gone link is remembered while a restart has not found its show's picture yet`() = runTest {
        dir.mkdirs()
        PictureFailures(File(dir, "failed-links.tsv")) { START_MS }.note(PictureLink(url("show")), PictureProblem.GONE)
        needs.value = listOf(NeededPicture(null, 0, null))
        keeper()
        needs.value = listOf(need("show", 0))
        advanceTimeBy(HOUR_MS)
        assertEquals(emptyList<String>(), asked)

        needs.value = emptyList()
        advanceTimeBy(HOUR_MS)
        needs.value = listOf(need("show", 0))
        runCurrent()
        assertEquals("forgotten once nothing has needed it for a while", 1, asked.size)
    }

    @Test
    fun `a failing network is left alone for longer each time and does not run through the whole list`() = runTest {
        answer = { PictureAnswer.No(PictureProblem.LINK) }
        needs.value = (0 until 50).map { need("p$it", place = it) }
        keeper()
        assertEquals("it stops after a few failures in a row", 4, asked.size)

        advanceTimeBy(HOUR_MS)
        assertTrue("asked ${asked.size} times in an hour", asked.size <= 40)
    }

    @Test
    fun `a picture already in the image cache is copied without the network`() = runTest {
        network.value = none
        cached[url("seen")] = byteArrayOf(7)
        needs.value = listOf(need("seen"), need("unseen"))
        keeper()

        assertEquals(emptyList<String>(), asked)
        assertEquals(listOf<Byte>(7), store.find(url("seen"))?.file?.readBytes()?.toList())
    }

    @Test
    fun `nothing is fetched while the player is buffering`() = runTest {
        holding = "the player is buffering"
        needs.value = listOf(need("one", 0))
        keeper()
        advanceTimeBy(60_000)
        assertEquals(emptyList<String>(), asked)

        holding = null
        advanceTimeBy(60_000)
        assertEquals(1, asked.size)
    }

    @Test
    fun `the report counts what has a picture and why the rest do not and names no link`() = runTest {
        network.value = none
        store.save(PictureLink(url("done")), byteArrayOf(1))
        needs.value = listOf(need("done"), need("done"), need("waiting"), NeededPicture(null, null, null))
        val facts = keeper().diagnostics()

        assertEquals(
            "4 downloaded, 2 with a saved picture, 2 without: 1 wait for a connection, 1 have no picture link",
            facts["pictures.downloadedItems"],
        )
        assertTrue(facts.values.none { "pictures.example" in it })
    }

    @Test
    fun `an expired custom youtube thumbnail falls back to hqdefault and saves under the stored link`() = runTest {
        val expired = "https://i.ytimg.com/vi/abc123DEF_0/hq720_custom_1.jpg"
        val fallback = "https://i.ytimg.com/vi/abc123DEF_0/hqdefault.jpg"
        answer = { requested ->
            if (requested == expired) PictureAnswer.No(PictureProblem.GONE) else PictureAnswer.Got(byteArrayOf(4, 5, 6))
        }
        needs.value = listOf(NeededPicture(expired, 0, 0))
        keeper()

        assertEquals(listOf(expired, fallback), asked)
        val saved = store.find(expired)
        assertNotNull(saved)
        assertEquals(true, saved?.sameLink)
        assertEquals(listOf<Byte>(4, 5, 6), saved?.file?.readBytes()?.toList())
    }

    @Test
    fun `a refused custom youtube thumbnail falls back to hqdefault and stops if hqdefault also fails`() = runTest {
        val refused = "https://i.ytimg.com/vi/xyz789UVW_1/hq720_custom_2.jpg"
        val fallback = "https://i.ytimg.com/vi/xyz789UVW_1/hqdefault.jpg"
        answer = { PictureAnswer.No(PictureProblem.GONE) }
        needs.value = listOf(NeededPicture(refused, 0, 0))
        keeper()

        assertEquals(listOf(refused, fallback), asked)
        assertNull(store.find(refused))
    }

    private companion object {
        const val START_MS = 1_000_000_000L
        const val HOUR_MS = 3_600_000L
    }
}
