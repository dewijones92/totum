package com.dewijones92.totum.video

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
        val reports = mutableListOf<JellyfinProgress>()

        override suspend fun browse(parent: String?, start: Int): HomeAnswer<JellyfinListing> = HomeAnswer.No("x")

        override fun streamUrl(item: JellyfinItem): HttpUrl = HttpUrl.of("https://x/s")

        override suspend fun progress(ids: List<String>): HomeAnswer<JellyfinProgressList> {
            hang?.await()
            return answer ?: HomeAnswer.Ok(JellyfinProgressList(listOfNotNull(held)))
        }

        override suspend fun report(progress: JellyfinProgress): HomeAnswer<JellyfinProgress> {
            reports += progress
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

    private fun TestScope.store() = JellyfinResumeStore(
        inner = local,
        api = { pi },
        offline = { offline },
        scope = this,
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
}
