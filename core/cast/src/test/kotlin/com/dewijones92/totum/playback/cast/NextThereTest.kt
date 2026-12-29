package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.random.Random

class NextThereTest {

    private val letGo = mutableListOf<String>()
    private val made = mutableListOf<String>()
    private val waiting = mutableListOf<() -> Unit>()
    private var atOnce = true
    private val next = NextThere(
        letGo = { letGo += it.mediaId },
        waitMs = 50,
        runs = { work -> if (atOnce) work() else waiting += work },
    )

    private fun of(id: String, settings: String = "boost OFF", item: CastItem = CastItem(id, "/a/$id")) =
        ReadyFor(item, "TV", CastFormat.HLS, settings)

    private fun walk(of: ReadyFor): SendingWalk {
        val there = There(of.receiver, of.format, TakesFiles { TakesFile.As(it.type) }, { true }, emptySet())
        val media = Media(of.item.mediaId, FileKind("audio/mpeg"))
        return SendingWalk(WantedThere(of.item, of.receiver, of.format, there.takes), PretendWays(media, there), memory)
            .also { made += "${of.item.mediaId} ${of.settings}" }
    }

    private val memory = SendingMemory()

    private fun ready(of: ReadyFor) = next.ready(of) { walk(of) }

    @Test
    fun `what was made ready is what plays, and only once`() {
        ready(of("two"))
        ready(of("two"))

        assertEquals("asked for twice, made once", listOf("two boost OFF"), made)
        assertNotNull(next.take(of("two")))
        assertNull(next.take(of("two")))
        assertEquals(emptyList<String>(), letGo)
    }

    @Test
    fun `with another setting, address or device it is thrown away`() {
        val changes = listOf(
            of("two", "boost STRONG"),
            of("two", item = CastItem("two", "/another/address")),
            of("two", item = CastItem("two", "/a/two", listening = true)),
            of("two", item = CastItem("two", "/a/two", skipsSilence = true)),
            of("two", item = CastItem("two", "/a/two", defaultSubtitleLanguage = "cy")),
            of("two").copy(receiver = "Another TV"),
            of("two").copy(format = CastFormat.DASH),
            of("three"),
        )
        changes.forEach { wanted ->
            ready(of("two"))
            assertNull("$wanted", next.take(wanted))
        }
        assertEquals(changes.map { "two" }, letGo)
    }

    @Test
    fun `a setting that changes while the last item plays makes it anew`() {
        ready(of("two"))
        ready(of("two", "boost STRONG"))

        assertEquals(listOf("two boost OFF", "two boost STRONG"), made)
        assertEquals(listOf("two"), letGo)
        assertNotNull(next.take(of("two", "boost STRONG")))
    }

    @Test
    fun `one that is forgotten before it was made is never made`() {
        atOnce = false
        ready(of("two"))
        next.forget("the queue changed")
        waiting.toList().forEach { it() }

        assertEquals(emptyList<String>(), made)
        assertNull(next.mediaId)
    }

    @Test
    fun `one that comes too late is let go when it comes`() {
        next.ready(of("two")) {
            assertNull("nobody waits longer than allowed", next.take(of("two")))
            walk(of("two"))
        }

        assertEquals(listOf("two"), letGo)
    }

    @Test
    fun `a source that breaks while it is made ready is no trouble for what plays`() {
        next.ready(of("two")) { error("no such file") }

        assertNull(next.take(of("two")))
    }

    @Test
    fun `however long the queue, one at most is held, and each is played or let go`() {
        val random = Random(7)
        var played = 0
        repeat(300) { n ->
            repeat(random.nextInt(1, 4)) { change -> ready(of("song $n", "setting $change")) }
            if (random.nextInt(5) == 0) next.forget("the queue changed")
            val settings = made.last().substringAfter("song $n ")
            if (next.mediaId != null && next.take(of("song $n", settings)) != null) played++
            assertSame(null, next.mediaId)
        }

        assertEquals(made.size, played + letGo.size)
    }
}
