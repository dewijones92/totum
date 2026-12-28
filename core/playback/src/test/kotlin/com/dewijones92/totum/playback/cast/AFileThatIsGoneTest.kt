package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.FileFacts
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.OriginalFirst
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Executor

/** The phone finds that the file it sends was deleted. The device does not know that: it waits, or calls it an end. */
class AFileThatIsGoneTest {

    private val refusals = mutableListOf<NearbyRefusal>()
    private val tv = FakeCastControl()
    private val player = bridge(onRefused = { refusals += it }).also { it.attach(tv) }

    private fun hasPlayedOne() {
        player.playsFromTheApp("one")
        listOf(1_000L, 30_000L).forEach { tv.hears(player, it) }
    }

    private val gone = WhyItFailed(SourceGone.WORDS, reason = Reason.FILE_IS_GONE)

    private val state: Int get() = player.snapshot().playbackState

    @Test
    fun `it is given up at once and the queue may go on, and the device is told to stop asking`() {
        hasPlayedOne()
        player.playsFromTheApp("two")

        player.fileGone("two")

        val gone = NearbyRefusal("two", "the file is no longer there", 0L, mayMoveOn = true, fileIsGone = true)
        assertEquals(listOf(gone), refusals)
        assertEquals("stop", tv.calls.last())
        assertFalse("it is not finished", state == Player.STATE_ENDED)
    }

    @Test
    fun `a device that calls it a normal stop two seconds later does not make it a played item`() {
        hasPlayedOne()
        player.playsFromTheApp("two")
        player.fileGone("two")

        tv.onEnded(false)
        tv.onEnded(true)
        player.fileGone("two")

        assertEquals("told once", 1, refusals.size)
        assertFalse(state == Player.STATE_ENDED)
        assertFalse(player.snapshot().playWhenReady)
    }

    @Test
    fun `a load that fails because of it is told once, as a file that is gone`() {
        hasPlayedOne()
        tv.onLoad = {
            player.fileGone("two")
            throw IOException("the device would not")
        }

        player.setMediaItems(listOf(FakeItem("two", "two")), startIndex = 0, startPositionMs = 0L)

        assertEquals(listOf(true), refusals.map { it.fileIsGone })
    }

    @Test
    fun `the first item of a connection waits with the reason, and so does one that was paused`() {
        player.playsFromTheApp("one")
        player.fileGone("one")
        assertEquals("the first", listOf(false to true), refusals.map { it.mayMoveOn to it.fileIsGone })

        hasPlayedOne()
        player.playsFromTheApp("two")
        player.setPlayWhenReady(false)
        player.fileGone("two")
        assertEquals("paused", false to true, refusals.last().run { mayMoveOn to fileIsGone })
    }

    @Test
    fun `what plays goes on with what the device has, and a stop short of the end is not a finish`() {
        hasPlayedOne()

        player.fileGone("one")
        player.fileGone("one")
        assertEquals("it still plays", emptyList<NearbyRefusal>(), refusals)
        assertFalse("stop" in tv.calls)

        tv.onEnded(false)

        assertEquals(listOf(NearbyRefusal("one", "the file is no longer there", 30_000L, true, true)), refusals)
        assertFalse(state == Player.STATE_ENDED)
    }

    @Test
    fun `what plays goes on right after a jump too, and an item only jumped to is given up at once`() {
        hasPlayedOne()
        player.seek(mediaItemIndex = 0, positionMs = 20_000L)
        player.seek(mediaItemIndex = 0, positionMs = 10_000L)

        player.fileGone("one")

        assertEquals("it still plays", emptyList<NearbyRefusal>(), refusals)
        assertFalse("stop" in tv.calls)

        player.setMediaItems(listOf(FakeItem("two", "two"), FakeItem("three", "three")), 0, 0L)
        tv.hears(player, 1_000L)
        tv.hears(player, 30_000L)
        player.seek(mediaItemIndex = 1, positionMs = 0L)
        player.fileGone("three")

        assertEquals(listOf("three" to true), refusals.map { it.mediaId to it.fileIsGone })
    }

    @Test
    fun `what plays to its end is finished though its file is gone`() {
        hasPlayedOne()
        player.fileGone("one")
        tv.hears(player, 119_000L)

        tv.onEnded(false)

        assertEquals(emptyList<NearbyRefusal>(), refusals)
        assertEquals(Player.STATE_ENDED, state)
    }

    @Test
    fun `late news about the item before changes nothing, and the next item fails for its own reason`() {
        hasPlayedOne()
        player.playsFromTheApp("two")
        player.fileGone("two")
        player.playsFromTheApp("three")

        player.fileGone("two")
        assertEquals("three goes on", 1, refusals.size)
        tv.onEnded(true)

        assertEquals("the receiver stopped with an error" to false, refusals.last().run { reason to fileIsGone })
    }

    /** [otherWay] is what the server answers when the device would not play the original. */
    private fun originals(io: Executor, otherWay: (String) -> NextWay): CastControlBridge<FakeItem> {
        val urlFor = { item: FakeItem, _: CastControl ->
            val url = "http://192.0.2.5/c/${item.id}/original.mp3"
            val file = FileFacts(FileKind("audio/mpeg", codec = null), bytes = 9)
            NearbyStream(url, direct = false, picture = false) { title, startAtMs ->
                CastLoad(
                    url,
                    "audio/mpeg",
                    title,
                    startAtMs,
                    picture = false,
                    file = file,
                    ifRefused = { otherWay(item.id) },
                )
            }
        }
        return bridge(urlFor = urlFor, io = io, onRefused = { refusals += it })
            .also { it.attach(OriginalFirst("TV", tv) { work -> work() }) }
    }

    @Test
    fun `an original that was given up is not sent another way when the device's error comes late`() {
        val player = originals(io = { work -> work.run() }) { id ->
            val converted = "http://192.0.2.5/c/$id/hls.m3u8"
            NextWay.Go(CastLoad(converted, CastFormat.HLS_MIME, id, 0L, picture = false))
        }
        player.playsFromTheApp("one")
        listOf(1_000L, 30_000L).forEach { tv.hears(player, it) }
        player.playsFromTheApp("two")
        player.fileGone("two")

        tv.onEnded(true)
        player.playsFromTheApp("three")

        assertEquals(listOf("one", "two", "three"), tv.loads)
        assertEquals(listOf("two"), refusals.map { it.mediaId })
    }

    @Test
    fun `nor when the device refuses it before it could be told to stop, and the next item is loaded once`() {
        val waiting = ArrayDeque<Runnable>()
        val runAll = { while (waiting.isNotEmpty()) waiting.removeFirst().run() }
        val player = originals(io = { work -> waiting += work }) { NextWay.Over(gone) }
        player.playsFromTheApp("one")
        runAll()
        listOf(1_000L, 30_000L).forEach { tv.hears(player, it) }
        tv.onLoad = {
            if (tv.loads.last() == "two") {
                player.fileGone("two")
                tv.onEnded(true)
                player.playsFromTheApp("three")
            }
        }

        player.playsFromTheApp("two")
        runAll()

        assertEquals(listOf("one", "two", "three"), tv.loads)
        assertEquals(listOf("two"), refusals.map { it.mediaId })
        assertTrue("stopped, then the next", tv.calls.indexOf("stop") < tv.calls.indexOfLast { it.startsWith("load:") })
    }

    @Test
    fun `play again asks for it again, and it is given up again`() {
        player.playsFromTheApp("one")
        player.fileGone("one")

        player.setPlayWhenReady(true)
        player.fileGone("one")

        assertEquals(listOf("one", "one"), tv.loads)
        assertEquals(2, refusals.size)
    }
}
