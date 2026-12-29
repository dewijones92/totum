package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.OfferedFormats
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.domain.AskedBy
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadPace
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.TriesSoFar
import com.dewijones92.totum.domain.WhatCame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.time.Duration.Companion.minutes

/** Who asked, which file came by which route, how fast it goes and how often it was tried (ADR 346). */
@OptIn(ExperimentalCoroutinesApi::class)
class ADownloadSaysWhatItIsTest {

    @get:Rule val temp = TemporaryFolder()

    private val address = HttpUrl.of("https://x.test/made-up")
    private val id = MediaItemId("a")
    private val talk = PlayableItem(
        MediaItem(id, SourceId("s"), "Made up", publishedAt = null, duration = 40.minutes, mediaUrl = address),
        PlayHandle.Video(address),
    )
    private val theSound = WhatCame(
        DownloadRoute.SIGNED_IN,
        FetchedFormat(Carries.SOUND, "251", "webm", audioCodec = "opus", kbps = 128, sizeBytes = 41_000_000),
        OfferedFormats(sounds = 0, films = 3, pictures = 0),
        passedOver = listOf("no sound by itself"),
    )
    private val store = InMemoryDownloadStore()
    private var strategy = DownloadStrategy { _, _, _ -> flow { awaitCancellation() } }

    private fun TestScope.manager(scope: CoroutineScope) = DefaultDownloadManager(
        temp.root,
        store,
        { item, target, audioOnly -> strategy.download(item, target, audioOnly) },
        scope,
        nowMs = { testScheduler.currentTime },
        clockMs = { NOON + testScheduler.currentTime },
        automaticMayUse = { !it.metered },
    )

    private fun TestScope.newScope() = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())

    private suspend fun DefaultDownloadManager.told(): DownloadFacts? = facts().first()[id]

    private fun steadily(seconds: Int, bytesPerSecond: Long = 2_000_000) = DownloadStrategy { _, target, _ ->
        flow {
            repeat(seconds) { second ->
                emit(DownloadState.Downloading(second * bytesPerSecond, 41_000_000, came = theSound))
                delay(1_000)
            }
            target.writeText("sound")
            emit(DownloadState.Downloaded(target.absolutePath, audioOnly = true))
        }
    }

    @Test
    fun `a running download says who asked, since when, which file by which route, and how fast it goes`() = runTest {
        val scope = newScope()
        val manager = manager(scope)
        strategy = steadily(seconds = 20)
        withDownloadOrigin(DownloadOrigin.AUTOMATIC) { manager.download(talk, audioOnly = true) }
        advanceTimeBy(8_500)

        val told = manager.told()!!

        assertEquals(AskedBy.THE_APP, told.askedBy)
        assertEquals(NOON, told.beganAtMs)
        assertEquals(theSound, told.came)
        assertEquals(2_000_000L, told.pace?.bytesPerSecond)
        assertEquals(12L, told.pace?.secondsLeft)
        assertEquals("the queue keeps to Wi-Fi here", true, told.wifiOnly)
        assertNull(told.endedAtMs)
        scope.cancel()
    }

    @Test
    fun `the speed goes when nothing comes any more`() = runTest {
        val scope = newScope()
        val manager = manager(scope)
        strategy = DownloadStrategy { _, _, _ ->
            flow {
                repeat(5) { second ->
                    emit(DownloadState.Downloading(second * 1_000_000L, 41_000_000, came = theSound))
                    delay(1_000)
                }
                awaitCancellation()
            }
        }
        manager.download(talk, audioOnly = true)
        advanceTimeBy(4_500)
        assertEquals(1_000_000L, manager.told()?.pace?.bytesPerSecond)

        advanceTimeBy(DownloadFactsBook.QUIET_AFTER_MS + 1_000)

        assertNull(manager.told()?.pace)
        assertEquals("the rest is still known", theSound, manager.told()?.came)
        scope.cancel()
    }

    @Test
    fun `a finished download still says it after a restart, and a deleted one takes it along`() = runTest {
        val first = newScope()
        strategy = steadily(seconds = 3)
        val before = manager(first)
        before.download(talk, audioOnly = true)
        advanceTimeBy(5_000)
        assertTrue(before.observeDownloads().first()[id] is DownloadState.Downloaded)
        first.cancel()

        val second = newScope()
        val after = manager(second)

        val told = after.told()!!
        assertEquals(AskedBy.A_PERSON, told.askedBy)
        assertEquals(theSound, told.came)
        assertEquals(NOON + 3_000, told.endedAtMs)
        assertNull("a speed is not kept", told.pace)

        after.delete(id)
        runCurrent()

        assertNull(after.told())
        assertFalse(factsFile().readText(), "\"a\"" in factsFile().readText())
        second.cancel()
    }

    @Test
    fun `while it is tried again it says which try this is and what stopped the last one`() = runTest {
        val scope = newScope()
        val manager = manager(scope)
        var tries = 0
        strategy = DownloadStrategy { _, _, _ ->
            flow {
                tries++
                if (tries == 1) emit(DownloadState.Failed("the connection broke")) else awaitCancellation()
            }
        }
        manager.download(talk, audioOnly = true)
        runCurrent()

        assertEquals("the connection broke", manager.told()?.tries?.lastFault)
        advanceTimeBy(LONGER_THAN_THE_FIRST_WAIT_MS)

        assertEquals("the second try runs", 2, tries)
        assertEquals("the connection broke", manager.told()?.tries?.lastFault)
        assertEquals(1, manager.told()?.tries?.attempt)
        scope.cancel()
    }

    private fun factsFile() = File(temp.root, DownloadFactsBook.FILE)

    @Test
    fun `the height that was asked for is told of a film, and never of a sound`() {
        val book = book()

        book.began(id, DownloadOrigin.HAND, soundOnly = false, mostHeight = 1080)
        assertEquals(1080, book.byItem.value[id]?.mostHeight)

        book.began(id, DownloadOrigin.HAND, soundOnly = true, mostHeight = 1080)
        assertNull(book.byItem.value[id]?.mostHeight)
    }

    private fun book() = DownloadFactsBook(factsFile(), clockMs = { 0L }, nowMs = { 0L })

    @Test
    fun `the file has a limit, and the oldest go first`() {
        var now = 0L
        val book = DownloadFactsBook(factsFile(), clockMs = { now }, nowMs = { 0L })
        repeat(DownloadFactsBook.MOST_KEPT + 2) {
            now = it.toLong()
            book.began(MediaItemId("$it"), DownloadOrigin.HAND, soundOnly = true)
        }

        val kept = book().byItem.value.keys

        assertEquals(DownloadFactsBook.MOST_KEPT, kept.size)
        assertFalse(MediaItemId("0") in kept || MediaItemId("1") in kept)
    }

    @Test
    fun `a broken file is no reason to stop`() {
        factsFile().writeText("{ not json")

        assertEquals(emptyMap<MediaItemId, DownloadFacts>(), book().byItem.value)
    }

    @Test
    fun `what is written down is read back as it was`() {
        val all = DownloadFacts(
            AskedBy.FOR_WIFI,
            1,
            2,
            soundOnly = true,
            came = theSound,
            pace = DownloadPace(3, 4),
            tries = TriesSoFar(2, 5, "gone"),
            mostHeight = 1080,
        )

        assertEquals(all, all.kept().asFacts())
        assertEquals(DownloadFacts(), DownloadFacts().kept().asFacts())
    }

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `a Pi of before says nothing of it, and a word of a newer one is not known`() {
        val item = """"id":"a","item":{"itemId":"a","sourceId":"s","title":"t","contentKind":"STANDARD",""" +
            """"playbackType":"VIDEO"},"state":"downloading","audioOnly":true"""

        assertNull(json.decodeFromString<HomeJob>("{$item}").facts)

        val newer = json.decodeFromString<HomeJob>(
            """{$item,"facts":{"askedBy":"A_ROBOT","route":"BY_PIGEON","carries":"SOUND","soundOnly":true,"x":1}}""",
        )
        assertEquals(DownloadFacts(soundOnly = true), newer.facts?.asFacts())
    }

    private companion object {
        const val NOON = 1_000_000_000L
        const val LONGER_THAN_THE_FIRST_WAIT_MS = 120_000L
    }
}
