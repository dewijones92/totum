package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.AskedBy
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.WhatCame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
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

/** What is told of a download is about the file that is there or comes, at every moment of its life (ADR 346). */
@OptIn(ExperimentalCoroutinesApi::class)
class WhatADownloadSaysStaysTrueTest {

    @get:Rule val temp = TemporaryFolder()

    private val address = HttpUrl.of("https://x.test/made-up")
    private val id = MediaItemId("a")
    private val talk = PlayableItem(
        MediaItem(id, SourceId("s"), "Made up", publishedAt = null, duration = null, mediaUrl = address),
        PlayHandle.Video(address),
    )
    private val picture =
        named(FetchedFormat(Carries.PICTURE, "137", "mp4", videoCodec = "avc1", height = 1080, sizeBytes = 900_000_000))
    private val itsSound =
        named(FetchedFormat(Carries.SOUND, "140", "m4a", "mp4a.40.2", kbps = 128, sizeBytes = 40_000_000))
    private val store = InMemoryDownloadStore()
    private val rule = MutableStateFlow(true)
    private var strategy = DownloadStrategy { _, _, _ -> flow { awaitCancellation() } }

    private fun named(format: FetchedFormat) = WhatCame(DownloadRoute.YT_DLP, format)

    private fun TestScope.manager(scope: CoroutineScope) = DefaultDownloadManager(
        temp.root,
        store,
        { item, target, audioOnly -> strategy.download(item, target, audioOnly) },
        scope,
        nowMs = { testScheduler.currentTime },
        clockMs = { testScheduler.currentTime },
        automaticMayUse = { !(rule.value && it.metered) },
        disk = StandardTestDispatcher(testScheduler),
        ruleChanges = rule,
    )

    private fun TestScope.newScope() = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())

    private suspend fun DefaultDownloadManager.told(): DownloadFacts? = facts().first()[id]

    private fun fetching(how: suspend FlowCollector<DownloadState>.(File) -> Unit) =
        DownloadStrategy { _, target, _ -> flow { how(target) } }

    private suspend fun FlowCollector<DownloadState>.bytes(came: WhatCame?, whole: Long, seconds: IntRange) =
        seconds.forEach {
            emit(DownloadState.Downloading(it * MB, whole, came = came))
            delay(1_000)
        }

    private suspend fun FlowCollector<DownloadState>.lands(target: File, audioOnly: Boolean) {
        target.writeText("made up")
        emit(DownloadState.Downloaded(target.absolutePath, audioOnly = audioOnly))
    }

    @Test
    fun `a film that comes as a picture and then its sound is a film to the end`() = runTest {
        val scope = newScope()
        val manager = manager(scope)
        strategy = fetching { target ->
            bytes(picture, 900 * MB, 0..9)
            bytes(itsSound, 40 * MB, 0..9)
            lands(target, audioOnly = false)
        }
        manager.download(talk, audioOnly = false)
        advanceTimeBy(9_500)
        assertEquals(MB, manager.told()?.pace?.bytesPerSecond)
        assertNull("its sound comes after it", manager.told()?.pace?.secondsLeft)

        val both = picture.format
            .copy(carries = Carries.FILM, id = "137+140", audioCodec = "mp4a.40.2", sizeBytes = 940_000_000)
        val film = named(both)
        advanceTimeBy(10_000)
        assertEquals(film, manager.told()?.came)
        assertEquals("the last file, so it is the time of the whole", 31L, manager.told()?.pace?.secondsLeft)
        advanceTimeBy(2_000)
        assertNotNull(manager.told()?.endedAtMs)
        assertEquals(film, manager.told()?.came)
        scope.cancel()
    }

    @Test
    fun `the time that a site takes to answer is no part of the speed`() = runTest {
        val scope = newScope()
        val manager = manager(scope)
        strategy = fetching {
            emit(DownloadState.Downloading(0, null))
            delay(12_000)
            bytes(itsSound, 40 * MB, 1..20)
        }
        manager.download(talk, audioOnly = true)

        advanceTimeBy(12_500)
        assertNull(manager.told()?.pace)
        advanceTimeBy(6_000)
        assertEquals(MB, manager.told()?.pace?.bytesPerSecond)
        scope.cancel()
    }

    @Test
    fun `what was on the disk before is no part of the speed`() = runTest {
        val scope = newScope()
        val manager = manager(scope)
        strategy = fetching {
            emit(DownloadState.Downloading(0, null))
            delay(8_000)
            bytes(itsSound, 900 * MB, 500..520)
        }
        manager.download(talk, audioOnly = true)

        advanceTimeBy(8_500)
        assertNull(manager.told()?.pace)
        advanceTimeBy(6_000)
        assertEquals(MB, manager.told()?.pace?.bytesPerSecond)
        scope.cancel()
    }

    @Test
    fun `the file of a try that was thrown away is not told of the bytes that come after it`() = runTest {
        val scope = newScope()
        val manager = manager(scope)
        strategy = fetching {
            bytes(picture, 900 * MB, 0..2)
            emit(DownloadState.Downloading(0, null))
            delay(1_000)
            bytes(came = null, 40 * MB, 1..9)
        }
        manager.download(talk, audioOnly = false)
        advanceTimeBy(3_500)
        assertEquals("no other file has come yet", picture, manager.told()?.came)

        advanceTimeBy(2_000)

        assertNull(manager.told()?.came)
        scope.cancel()
    }

    @Test
    fun `a copy that cannot be read says it stopped now, and not when it had come well`() = runTest {
        val scope = newScope()
        val manager = manager(scope)
        strategy = fetching { lands(it, audioOnly = true) }
        manager.download(talk, audioOnly = true)
        advanceTimeBy(60_000)

        manager.markUnreadable(id, "it cannot be read")

        assertEquals(60_000L, manager.told()?.endedAtMs)
        scope.cancel()
    }

    @Test
    fun `a change of the rule for mobile data is told at once`() = runTest {
        val scope = newScope()
        val manager = manager(scope)
        withDownloadOrigin(DownloadOrigin.AUTOMATIC) { manager.download(talk, audioOnly = true) }
        runCurrent()
        var last: DownloadFacts? = null
        scope.launch { manager.facts().collect { last = it[id] } }
        runCurrent()
        assertEquals(true, last?.wifiOnly)

        rule.value = false
        runCurrent()

        assertEquals(false, last?.wifiOnly)
        scope.cancel()
    }

    private suspend fun TestScope.aSoundIsHereAndItsFilmIsAskedFor(first: CoroutineScope): DownloadFacts {
        val manager = manager(first)
        strategy = fetching {
            bytes(itsSound, 40 * MB, 0..2)
            lands(it, audioOnly = true)
        }
        manager.download(talk, audioOnly = true)
        advanceTimeBy(5_000)
        val sound = manager.told()!!
        assertNotNull(sound.endedAtMs)
        strategy = fetching { awaitCancellation() }
        manager.replace(talk, audioOnly = false, maxHeight = null)
        advanceTimeBy(5_000)
        assertEquals(sound.copy(wifiOnly = null), manager.told()?.copyHeld)
        first.cancel()
        return sound
    }

    @Test
    fun `the copy that stays is known again when its new one is cancelled after a restart`() = runTest {
        val first = newScope()
        val sound = aSoundIsHereAndItsFilmIsAskedFor(first)

        val second = newScope()
        val manager = manager(second)
        advanceTimeBy(5_000)
        assertNull("the film is on its way again", manager.told()?.endedAtMs)
        manager.cancel(id)
        advanceTimeBy(5_000)

        assertEquals(sound, manager.told())
        second.cancel()
    }

    @Test
    fun `the copy that stays is known again when its new one is given up after too many restarts`() = runTest {
        val first = newScope()
        val sound = aSoundIsHereAndItsFilmIsAskedFor(first)

        repeat(2) {
            val again = newScope()
            manager(again)
            advanceTimeBy(5_000)
            again.cancel()
        }
        val last = newScope()
        val manager = manager(last)
        advanceTimeBy(5_000)

        assertTrue("it was given up", id in manager.failedUpgrades.value)
        assertEquals(sound, manager.told())
        last.cancel()
    }

    private fun TestScope.book() = DownloadFactsBook(
        DownloadFactsFile(File(temp.root, DownloadFactsFile.NAME)),
        clockMs = { testScheduler.currentTime },
        nowMs = { testScheduler.currentTime },
        backgroundScope,
        StandardTestDispatcher(testScheduler),
    )

    @Test
    fun `a new copy that is cancelled before the file is read leaves the facts of the old one`() = runTest {
        val sound = DownloadFacts(AskedBy.THE_APP, 1, 2, soundOnly = true, came = itsSound)
        DownloadFactsFile(File(temp.root, DownloadFactsFile.NAME)).write(mapOf(id to sound))
        val book = book()

        book.began(id, DownloadOrigin.HAND, soundOnly = false, replaces = true)
        book.backToTheCopyHeld(id)
        runCurrent()

        assertEquals(sound, book.byItem.value[id])
    }

    @Test
    fun `with very many begun at once the first ones, which run, keep their facts`() = runTest {
        val book = book()
        repeat(DownloadFactsBook.MOST_KEPT + 200) {
            advanceTimeBy(1)
            book.began(MediaItemId("$it"), DownloadOrigin.HAND, soundOnly = true)
        }
        advanceTimeBy(5_000)

        val first = MediaItemId("0")
        book.heard(first, DownloadState.Downloading(1, 2, came = itsSound))

        assertEquals(itsSound, book.byItem.value[first]?.came)
    }

    @Test
    fun `an old speed goes too when it was another download that had news last`() = runTest {
        val book = book()
        val other = MediaItemId("b")
        listOf(id, other).forEach { book.began(it, DownloadOrigin.HAND, soundOnly = true) }
        var last = emptyMap<MediaItemId, DownloadFacts>()
        backgroundScope.launch { book.byItem.untilTheSpeedIsOld(book).collect { last = it } }

        (1..20).forEach { second ->
            if (second <= 4) book.moved(id, DownloadState.Downloading(second * MB, null))
            book.moved(other, DownloadState.Downloading(second * MB, null))
            advanceTimeBy(1_000)
        }
        assertNull("the first stands still", last[id]?.pace)
        assertEquals("the other goes on as before", MB, last[other]?.pace?.bytesPerSecond)

        advanceTimeBy(DownloadFactsBook.QUIET_AFTER_MS)

        assertNull(last[other]?.pace)
    }

    private companion object {
        const val MB = 1_000_000L
    }
}
