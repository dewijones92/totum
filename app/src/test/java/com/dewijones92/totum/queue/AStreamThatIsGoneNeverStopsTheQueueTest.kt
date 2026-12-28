package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.LocalCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.Refusal
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * ADR 327: a stream that failed and does not resolve any more. No second failure follows, so the queue stood still.
 * It goes on with what is left of the item, and then with the next one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AStreamThatIsGoneNeverStopsTheQueueTest : WithTheRealQueueAndRecovery() {

    @Before
    fun nothingIsKeptAtHome() {
        homeHeight = null
    }

    private val film = PlayableItem(
        item = MediaItem(
            id = MediaItemId("a-film"),
            sourceId = SourceId("films"),
            title = "a film",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of(FILM),
        ),
        handle = PlayHandle.Podcast(),
    )

    /** [ID] plays from its site, with no sound at an address of its own, and then its site gives nothing any more. */
    private suspend fun TestScope.goneWhilePlaying(vararg after: PlayableItem): PlaybackQueue {
        onItsSite(withItsSoundAlone = false)
        val queue = queue()
        queue.playAll(listOf(video()) + after)
        assertEquals(STREAM to 1, settled())
        goneFromItsSite()
        return queue
    }

    private fun reasons() = refused.map { it.reason }

    private fun PlaybackQueue.current() = nowPlaying.value?.item?.id?.value

    @Test
    fun `a copy on the disk plays from the same place, though it is only the sound`() = runTest {
        onItsSite()
        queue().playNow(video())
        assertEquals(STREAM to 1, settled())
        goneFromItsSite()
        onDisk[ID] = LocalCopy("/data/sound.m4a", audioOnly = true)

        assertEquals("/data/sound.m4a" to 2, fails())

        assertEquals(PLACE, controller.lastStartPositionMs)
        assertEquals(listOf("disk: true"), asked)
        assertEquals(emptyList<Refusal?>(), reasons())
    }

    @Test
    fun `a copy at home that is taller than this device shows well plays from the same place`() = runTest {
        homeHeight = 2160
        goneWhilePlaying()

        assertEquals(HOME to 2, fails())

        assertEquals(PLACE, controller.lastStartPositionMs)
        assertEquals("with its picture", false, controller.lastAudioOnly)
    }

    @Test
    fun `its sound plays on while that lasts, and then the next item, with one message`() = runTest {
        onItsSite()
        onItsSite(AFTER)
        queue().playAll(listOf(video(), video(AFTER)))
        assertEquals(STREAM to 1, settled())
        goneFromItsSite()

        assertEquals(SOUND to 2, fails())
        assertEquals(PLACE, controller.lastStartPositionMs)
        assertEquals("its sound gets one more chance", SOUND to 3, fails())
        assertEquals(emptyList<Refusal?>(), reasons())

        assertEquals(streamOf(AFTER) to 4, fails())
        assertEquals("with its picture", false, controller.lastAudioOnly)
        assertEquals("no reason of our own: signed out, it says to sign in", listOf<Refusal?>(null), reasons())
    }

    @Test
    fun `with nothing left the next item plays at once, after every way was asked`() = runTest {
        onItsSite(AFTER)
        goneWhilePlaying(video(AFTER))

        assertEquals(streamOf(AFTER) to 2, fails())

        assertEquals(
            listOf("disk: false", "whole file: false") +
                listOf("taller copy: false", "sound: false", "taller copy, after the sound: false"),
            asked,
        )
        assertEquals(listOf<Refusal?>(null), reasons())
    }

    @Test
    fun `a stream that is still given out but never plays is told as that`() = runTest {
        onItsSite(withItsSoundAlone = false)
        onItsSite(AFTER)
        queue().playAll(listOf(video(), video(AFTER)))
        assertEquals(STREAM to 1, settled())

        assertEquals(STREAM to 2, fails())
        assertEquals(streamOf(AFTER) to 3, fails())

        assertEquals(listOf<Refusal?>(Refusal.StreamWillNotPlay), reasons())
    }

    @Test
    fun `with auto-play off it stops there and says so`() = runTest {
        autoPlay = false
        onItsSite(AFTER)
        val queue = goneWhilePlaying(video(AFTER))

        assertEquals(STREAM to 1, fails())

        assertEquals(ID, queue.current())
        assertEquals(1, refused.size)
    }

    @Test
    fun `the sleep timer's last item is the last one, also when its stream is gone`() = runTest {
        sleepAfter = ID
        onItsSite(AFTER)
        val queue = goneWhilePlaying(video(AFTER))

        assertEquals(STREAM to 1, fails())
        assertEquals(ID, queue.current())
    }

    @Test
    fun `an item that was paused does not start the next one`() = runTest {
        onItsSite(AFTER)
        val queue = goneWhilePlaying(video(AFTER))
        controller.togglePlayPause()

        assertEquals(STREAM to 1, fails())
        assertEquals(ID, queue.current())
    }

    @Test
    fun `items that follow by themselves are told once in ten minutes, and a tapped one always`() = runTest {
        listOf(BEFORE, AFTER).forEach { onItsSite(it, withItsSoundAlone = false) }
        val queue = goneWhilePlaying(video(BEFORE), video(AFTER), film)
        assertEquals(streamOf(BEFORE) to 2, fails())
        assertEquals(1, refused.size)

        later(A_MOMENT)
        goneFromItsSite(BEFORE)
        assertEquals(streamOf(AFTER) to 3, fails(id = BEFORE))
        assertEquals("the second one says nothing", 1, refused.size)

        later(A_MOMENT)
        onItsSite(BEFORE, withItsSoundAlone = false)
        queue.playAt(1, reason = null)
        assertEquals(streamOf(BEFORE) to 4, settled())
        goneFromItsSite(BEFORE)
        assertEquals(streamOf(AFTER) to 5, fails(id = BEFORE))
        assertEquals("this one was tapped", 2, refused.size)

        later(TEN_MINUTES)
        goneFromItsSite(AFTER)
        assertEquals(FILM to 6, fails(id = AFTER))
        assertEquals("ten minutes on", 3, refused.size)
    }

    @Test
    fun `with no network it waits where it is, and the queue is not gone through`() = runTest {
        onItsSite()
        onItsSite(AFTER)
        val queue = queue()
        queue.playAll(listOf(video(), video(AFTER)))
        settled()
        assertEquals("the stream gets its second chance", STREAM to 2, fails())
        offline = true
        val lookedUp = engine.extractCalls

        assertEquals(STREAM to 2, fails())
        assertEquals(ID, queue.current())
        assertEquals("nothing is asked for", lookedUp, engine.extractCalls)
        assertEquals(emptyList<Refusal?>(), reasons())

        offline = false
        assertEquals("the same item goes on", STREAM to 3, settled())
        assertEquals(PLACE, controller.lastStartPositionMs)
        assertEquals("with its picture", false, controller.lastAudioOnly)
    }

    @Test
    fun `while YouTube asks to wait only one more item is asked for, and one that needs no asking plays`() = runTest {
        asksToWait = true
        val queue = goneWhilePlaying(video(BEFORE), video(AFTER), film)
        onItsSite(AFTER)
        val lookedUp = engine.extractCalls

        assertEquals(FILM to 2, fails())

        assertEquals("the item itself and the one after it", lookedUp + 2, engine.extractCalls)
        assertEquals("nothing left the queue", 4, queue.state.value.entries.size)
    }

    @Test
    fun `an item that was looked up already plays while YouTube asks to wait`() = runTest {
        asksToWait = true
        onItsSite(AFTER)
        goneWhilePlaying(video(BEFORE), video(AFTER), film)
        resolver.resolve(video(AFTER), "ahead of its turn")
        val lookedUp = engine.extractCalls

        assertEquals(streamOf(AFTER) to 2, fails())

        assertEquals(lookedUp + 2, engine.extractCalls)
    }

    @Test
    fun `while YouTube asks to wait the next item is still asked for, because it may be served`() = runTest {
        asksToWait = true
        onItsSite(AFTER)
        goneWhilePlaying(video(AFTER))

        assertEquals(streamOf(AFTER) to 2, fails())
    }

    private companion object {
        const val FILM = "https://films.test/a-film.mkv"
        const val TEN_MINUTES = 600_000L
    }
}
