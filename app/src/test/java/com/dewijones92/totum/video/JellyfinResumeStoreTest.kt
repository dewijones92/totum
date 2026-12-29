package com.dewijones92.totum.video

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.JellyfinApi
import com.dewijones92.totum.data.jellyfin.JellyfinItem
import com.dewijones92.totum.data.jellyfin.JellyfinListing
import com.dewijones92.totum.data.jellyfin.JellyfinProgress
import com.dewijones92.totum.data.jellyfin.JellyfinProgressList
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.playback.Chosen
import com.dewijones92.totum.playback.PlaybackProgressStore
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class JellyfinResumeStoreTest {

    private val film = MediaItemId("jellyfin:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
    private val jid = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

    private class FakeJellyfin : JellyfinApi {
        var held: JellyfinProgress? = null
        var answer: HomeAnswer<JellyfinProgressList>? = null
        var hang: CompletableDeferred<Unit>? = null
        var reportHang: CompletableDeferred<Unit>? = null
        var refusal: HomeAnswer.No? = null
        val reports = mutableListOf<JellyfinProgress>()
        var reads = 0

        override suspend fun browse(parent: String?, start: Int): HomeAnswer<JellyfinListing> = HomeAnswer.No("x")

        override fun streamUrl(item: JellyfinItem): HttpUrl = HttpUrl.of("https://x/s")

        override suspend fun progress(ids: List<String>): HomeAnswer<JellyfinProgressList> {
            reads++
            hang?.await()
            return answer ?: HomeAnswer.Ok(JellyfinProgressList(listOfNotNull(held)))
        }

        override suspend fun report(progress: JellyfinProgress): HomeAnswer<JellyfinProgress> {
            reports += progress
            reportHang?.await()
            refusal?.let { return it }
            held = progress
            return HomeAnswer.Ok(progress)
        }
    }

    private val memory = InMemoryPlaybackProgressStore()
    private var savedAt: Long? = 1_000L
    private val local: PlaybackProgressStore = object : PlaybackProgressStore by memory {
        override suspend fun lastSavedAtEpochMs(itemId: MediaItemId): Long? = savedAt
    }
    private val pi = FakeJellyfin()
    private var offline = false
    private var now = 100_000L
    private var disk = "{}"
    private var token = "first sign-in"
    private val nobody = HomeAnswer.No("ℹ️ no Jellyfin user is set up", 503, notSetUp = true)

    private fun TestScope.store() = JellyfinResumeStore(
        inner = local,
        api = { pi },
        offline = { offline },
        scope = this,
        unsent = UnsentPositions(
            load = { UnsentPositions.decode(disk) },
            keep = { disk = UnsentPositions.encode(it) },
        ),
        signIn = { token },
        clock = { now },
        readTimeoutMs = 1_500,
        pushEveryMs = 30_000,
    )

    @Test
    fun `a newer position on Jellyfin is taken as the resume point and kept on the phone`() = runTest {
        memory.save(film, 60_000, 7_200_000, Chosen.NO)
        pi.held = JellyfinProgress(jid, 900_000, 7_200_000, false, atMs = 5_000)
        assertEquals(900_000L, store().resumePositionMs(film))
        assertEquals(900_000L, memory.resumePositionMs(film))
    }

    @Test
    fun `a newer position on the phone is kept and Jellyfin's older one is ignored`() = runTest {
        memory.save(film, 900_000, 7_200_000, Chosen.NO)
        savedAt = 9_000
        pi.held = JellyfinProgress(jid, 60_000, 7_200_000, false, atMs = 5_000)
        assertEquals(900_000L, store().resumePositionMs(film))
    }

    @Test
    fun `offline the phone's own position is used and the Pi is not asked`() = runTest {
        memory.save(film, 60_000, 7_200_000, Chosen.NO)
        pi.held = JellyfinProgress(jid, 900_000, 7_200_000, false, atMs = 5_000)
        offline = true
        assertEquals(60_000L, store().resumePositionMs(film))
    }

    @Test
    fun `a Pi that hangs costs the start at most the read timeout and the phone's position is used`() = runTest {
        memory.save(film, 60_000, 7_200_000, Chosen.NO)
        pi.hang = CompletableDeferred()
        val answer = store().resumePositionMs(film)
        assertEquals(60_000L, answer)
        assertEquals(1_500L, testScheduler.currentTime)
    }

    @Test
    fun `a Pi that says no leaves the phone's position alone`() = runTest {
        memory.save(film, 60_000, 7_200_000, Chosen.NO)
        pi.answer = HomeAnswer.No("❌ down")
        assertEquals(60_000L, store().resumePositionMs(film))
    }

    @Test
    fun `finished on Jellyfin and newer means finished here`() = runTest {
        memory.save(film, 60_000, 7_200_000, Chosen.NO)
        pi.held = JellyfinProgress(jid, 0, 7_200_000, true, atMs = 5_000)
        assertNull(store().resumePositionMs(film))
        assertEquals(PlayState.Played, memory.playState(film))
    }

    @Test
    fun `an item that is not Jellyfin never touches the Pi`() = runTest {
        val other = MediaItemId("yt:abc")
        memory.save(other, 5_000, 100_000, Chosen.NO)
        pi.hang = CompletableDeferred()
        assertEquals(5_000L, store().resumePositionMs(other))
        store().save(other, 6_000, 100_000, Chosen.NO)
        advanceTimeBy(60_000)
        assertTrue(pi.reports.isEmpty())
    }

    @Test
    fun `saves are sent at most every thirty seconds, with the last one as the trailing edge`() = runTest {
        val store = store()
        store.save(film, 10_000, 7_200_000, Chosen.NO)
        store.save(film, 20_000, 7_200_000, Chosen.NO)
        store.save(film, 30_000, 7_200_000, Chosen.NO)
        runCurrent()
        assertTrue(pi.reports.isEmpty())
        advanceTimeBy(30_001)
        runCurrent()
        assertEquals(listOf(30_000L), pi.reports.map { it.positionMs })
        assertEquals(now, pi.reports.single().atMs)
    }

    @Test
    fun `a seek is sent at once`() = runTest {
        store().save(film, 500_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()
        assertEquals(listOf(500_000L), pi.reports.map { it.positionMs })
    }

    @Test
    fun `an adopted position is not echoed back to the Pi`() = runTest {
        val store = store()
        store.save(film, 500_000, 7_200_000, Chosen.AS_A_RECORD)
        advanceTimeBy(60_000)
        assertTrue(pi.reports.isEmpty())
    }

    @Test
    fun `marking played by hand tells the Pi at once`() = runTest {
        store().setPlayed(film, true)
        runCurrent()
        assertEquals(listOf(true), pi.reports.map { it.played })
    }

    @Test
    fun `a position from offline is sent when there is a connection, with the time it was made`() = runTest {
        val store = store()
        offline = true
        store.save(film, 10_000, 7_200_000, Chosen.NO)
        now = 130_000L
        store.save(film, 40_000, 7_200_000, Chosen.NO)
        advanceTimeBy(60_000)
        assertTrue(pi.reports.isEmpty())

        offline = false
        now = 9_000_000L
        store.sendUnsent("test")
        assertEquals(listOf(JellyfinProgress(jid, 40_000, 7_200_000, false, atMs = 130_000)), pi.reports)
        store.sendUnsent("test")
        assertEquals("sent once, not again", 1, pi.reports.size)
    }

    @Test
    fun `an unsent position outlives the app being closed`() = runTest {
        offline = true
        store().save(film, 40_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()
        offline = false
        store().sendUnsent("the app started")
        assertEquals(listOf(40_000L), pi.reports.map { it.positionMs })
        assertEquals(100_000L, pi.reports.single().atMs)
    }

    @Test
    fun `a position the Pi did not take is kept, and goes once it takes another`() = runTest {
        val store = store()
        val other = "cccccccccccccccccccccccccccccccc"
        pi.refusal = HomeAnswer.No("❌ no answer", unreachable = true)
        store.save(film, 40_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()
        pi.refusal = null
        pi.reports.clear()
        store.save(MediaItemId("jellyfin:$other"), 5_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()
        assertEquals(listOf(other to 5_000L, jid to 40_000L), pi.reports.map { it.id to it.positionMs })
        assertTrue(UnsentPositions.decode(disk).isEmpty())
    }

    @Test
    fun `one refused position does not stop the others, and all are tried again ten minutes later`() = runTest {
        disk = UnsentPositions.encode(
            listOf(JellyfinProgress("a", 1_000, atMs = 1), JellyfinProgress("b", 2_000, atMs = 2)),
        )
        pi.refusal = HomeAnswer.No("❌ Jellyfin did not take the position", 502)
        val store = store()
        store.sendUnsent("test")
        assertEquals(listOf("a", "b"), pi.reports.map { it.id })
        assertEquals(2, UnsentPositions.decode(disk).size)

        pi.refusal = null
        pi.reports.clear()
        store.save(film, 5_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()
        assertEquals("a refusal is not asked about again with every push", listOf(jid), pi.reports.map { it.id })

        pi.reports.clear()
        now += JellyfinResumeStore.RETRY_REFUSED_MS
        store.save(film, 6_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()
        assertEquals(listOf(jid, "a", "b"), pi.reports.map { it.id })
        assertTrue(UnsentPositions.decode(disk).isEmpty())
    }

    @Test
    fun `a home server with nobody to keep places for is asked once in a play, and says so once`() = runTest {
        Breadcrumbs.clear()
        pi.answer = nobody
        pi.refusal = nobody
        val store = store()
        memory.save(film, 60_000, 7_200_000, Chosen.NO)

        assertEquals(60_000L, store.resumePositionMs(film))
        repeat(10) { push ->
            store.save(film, 70_000L + push, 7_200_000, Chosen.NO)
            advanceTimeBy(30_001)
        }
        store.save(film, 90_000, 7_200_000, Chosen.BY_SEEKING)
        store.sendUnsent("the network is back")
        store.resumePositionMs(film)
        runCurrent()

        assertEquals("asked at the start and never again", 1, pi.reads)
        assertEquals(emptyList<JellyfinProgress>(), pi.reports)
        assertEquals("the newest place waits", listOf(90_000L), UnsentPositions.decode(disk).map { it.positionMs })
        assertEquals(1, Breadcrumbs.snapshot().count { "keeps no places" in it.message })
    }

    @Test
    fun `a play that asked nothing at its start is refused once and not every thirty seconds`() = runTest {
        pi.refusal = nobody
        val store = store()
        repeat(10) { push ->
            store.save(film, 70_000L + push, 7_200_000, Chosen.NO)
            advanceTimeBy(30_001)
        }
        assertEquals(1, pi.reports.size)
    }

    @Test
    fun `another item asks again, and once there is a user everything that waited goes`() = runTest {
        val other = "cccccccccccccccccccccccccccccccc"
        pi.answer = nobody
        pi.refusal = nobody
        val store = store()
        store.resumePositionMs(film)
        store.save(film, 40_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()

        pi.answer = null
        pi.refusal = null
        store.resumePositionMs(MediaItemId("jellyfin:$other"))
        store.save(MediaItemId("jellyfin:$other"), 5_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()

        assertEquals(2, pi.reads)
        assertEquals(listOf(other to 5_000L, jid to 40_000L), pi.reports.map { it.id to it.positionMs })
        assertTrue(UnsentPositions.decode(disk).isEmpty())
    }

    @Test
    fun `ten minutes later it is asked again, so who sets it up need do nothing on the phone`() = runTest {
        pi.refusal = nobody
        val store = store()
        store.save(film, 40_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()

        pi.refusal = null
        now += JellyfinResumeStore.RETRY_REFUSED_MS - 1
        store.sendUnsent("the network is back")
        assertEquals("not yet", 1, pi.reports.size)

        now += 1
        store.save(film, 50_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()
        assertEquals(listOf(40_000L, 50_000L), pi.reports.map { it.positionMs })
        assertTrue(UnsentPositions.decode(disk).isEmpty())
    }

    @Test
    fun `an item that got no answer has not been asked for yet`() = runTest {
        val other = MediaItemId("jellyfin:cccccccccccccccccccccccccccccccc")
        pi.answer = nobody
        val store = store()
        store.resumePositionMs(film)

        pi.hang = CompletableDeferred()
        store.resumePositionMs(other)
        pi.hang = null
        pi.answer = null
        store.resumePositionMs(other)

        assertEquals("the film, the read without an answer, and the one after it", 3, pi.reads)
    }

    @Test
    fun `a new sign-in asks again, and so does an app start`() = runTest {
        pi.refusal = nobody
        val store = store()
        store.save(film, 40_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()
        store.save(film, 50_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()
        assertEquals(1, pi.reports.size)

        token = "second sign-in"
        store.save(film, 60_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()
        assertEquals("the new sign-in", listOf(40_000L, 60_000L), pi.reports.map { it.positionMs })

        pi.refusal = null
        store().sendUnsent("the app started")
        assertEquals("the app start", listOf(40_000L, 60_000L, 60_000L), pi.reports.map { it.positionMs })
    }

    @Test
    fun `a newer position made while an older one is being sent is not lost`() = runTest {
        val store = store()
        pi.reportHang = CompletableDeferred()
        store.save(film, 40_000, 7_200_000, Chosen.BY_SEEKING)
        runCurrent()
        now = 200_000L
        store.save(film, 90_000, 7_200_000, Chosen.NO)
        pi.reportHang?.complete(Unit)
        runCurrent()
        assertEquals(listOf(90_000L), UnsentPositions.decode(disk).map { it.positionMs })
        advanceTimeBy(30_001)
        assertEquals(listOf(40_000L, 90_000L), pi.reports.map { it.positionMs })
    }

    @Test
    fun `a position that has waited over thirty days is given up on`() = runTest {
        disk = UnsentPositions.encode(listOf(JellyfinProgress(jid, 40_000, atMs = 1_000)))
        now = 1_001L + JellyfinResumeStore.KEEP_UNSENT_MS
        store().sendUnsent("test")
        assertTrue(pi.reports.isEmpty())
        assertTrue(UnsentPositions.decode(disk).isEmpty())
    }

    @Test
    fun `marking unplayed by hand reports zero with the stored duration preserved`() = runTest {
        memory.save(film, 900_000, 7_200_000, Chosen.NO)

        store().setPlayed(film, false)
        runCurrent()

        assertEquals(
            listOf(JellyfinProgress(jid, 0, 7_200_000, played = false, atMs = now)),
            pi.reports,
        )
        assertEquals(PlayState.Unplayed, memory.playState(film))
    }

    @Test
    fun `an offline mark as unplayed keeps resume at zero against an older Jellyfin position`() = runTest {
        memory.save(film, 900_000, 7_200_000, Chosen.NO)
        pi.held = JellyfinProgress(jid, 900_000, 7_200_000, played = false, atMs = 50_000)
        offline = true
        val store = store()
        store.setPlayed(film, false)
        runCurrent()

        offline = false
        assertNull(store.resumePositionMs(film))
        assertEquals(PlayState.Unplayed, memory.playState(film))

        pi.held = JellyfinProgress(jid, 1_200_000, 7_200_000, played = false, atMs = now + 5_000)
        assertEquals(1_200_000L, store.resumePositionMs(film))
        assertTrue(UnsentPositions.decode(disk).isEmpty())
    }
}
