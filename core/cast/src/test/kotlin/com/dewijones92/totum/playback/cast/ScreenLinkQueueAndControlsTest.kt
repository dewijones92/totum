package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.FirstUses
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ScreenLinkQueueAndControlsTest {

    private var now = 1_000L

    private class FakeQueue : ScreenQueue {
        var version = 7L
        var coming = false
        val asked = mutableListOf<Pair<Int?, Int>>()
        val played = mutableListOf<Pair<Int, String>>()
        var refusal: String? = null
        var startRefusal: String? = null
        var started = 0

        override fun version(): Long = version

        override fun nextIsComing(): Boolean = coming

        override fun startCurrent(): String? {
            started++
            return startRefusal
        }

        override fun page(from: Int?, count: Int): ScreenQueuePage {
            asked += from to count
            val start = from ?: 2
            return ScreenQueuePage(
                version = version,
                total = 6_869,
                current = 3,
                from = start,
                rows = (start until start + 2).map { at ->
                    ScreenQueueRow(
                        key = "id$at",
                        position = at,
                        title = "Title \"$at\"",
                        facts = listOf("📺 Channel $at", "👁️ 1.2K views"),
                        length = "12:34",
                        thumbnail = "https://i.ytimg.com/vi/id$at/hqdefault.jpg",
                        played = if (at < 3) ScreenRowPlayed.PLAYED else ScreenRowPlayed.UNPLAYED,
                        current = at == 3,
                        blurred = at == 2,
                    )
                },
            )
        }

        override fun play(position: Int, key: String): String? {
            played += position to key
            return refusal
        }
    }

    private val queue = FakeQueue()
    private val commands = mutableListOf<Pair<String, ScreenTransportCommand>>()
    private val seeks = mutableListOf<Pair<String, Long>>()

    private fun phoneLink() = ScreenLink(
        "k3y",
        { "<html>receiver</html>".toByteArray() },
        { now },
        pollWaitMs = 0,
        queue = { queue },
    ).also { link ->
        link.onCommand = { id, command -> commands += id to command }
        link.onSeek = { id, positionMs -> seeks += id to positionMs }
    }

    private val link = phoneLink()

    private val pi = ScreenLink(null, { "<html/>".toByteArray() }, { now }, pollWaitMs = 0, host = ScreenHost.PI)
        .also { it.onSeek = { id, positionMs -> seeks += id to positionMs } }

    private fun ScreenLink.get(path: String) =
        replyTo(HttpRequest("GET", path, mapOf("x-totum-screen" to "1"), "192.168.0.20")) as HttpReply.Bytes

    private fun get(path: String) = link.get(path)

    private fun HttpReply.Bytes.text() = String(body)

    private val proved = mutableListOf<FirstUses.Use>()

    @Before
    fun setUp() {
        FirstUses.resetForTest()
        FirstUses.configure(
            realPhone = true,
            notAPhoneBecause = "",
            memory = object : FirstUses.Memory {
                override fun load(): List<FirstUses.Use> = emptyList()

                override fun save(uses: List<FirstUses.Use>) {
                    proved.clear()
                    proved += uses
                }
            },
        )
        get("/screen/hello?key=k3y&name=PC&id=pc1&tab=t1")
    }

    @After
    fun tearDown() = FirstUses.resetForTest()

    @Test
    fun `the new calls need the key like every other, and do nothing without it`() {
        assertEquals(Http.CLIENT_ERROR, get("/screen/do?key=wrong&id=pc1&action=next").status)
        assertEquals(Http.CLIENT_ERROR, get("/screen/queue?key=wrong&id=pc1").status)
        assertEquals(Http.CLIENT_ERROR, get("/screen/do?id=pc1&action=next").status)

        assertTrue(commands.isEmpty())
        assertTrue(queue.asked.isEmpty())
    }

    @Test
    fun `each play control on the page reaches the phone as its command, for the screen that pressed it`() {
        link.nowPlaying = NowPlaying("Peep Show", null, playing = true, onScreen = null)
        listOf("playpause", "back", "forward", "previous", "next").forEach {
            assertEquals(it, Http.OK, get("/screen/do?key=k3y&id=pc1&action=$it&tab=t1").status)
        }
        assertEquals(Http.OK, get("/screen/do?key=k3y&id=pc1&action=seek&pos=93000&here=0").status)

        assertEquals(
            listOf(
                ScreenTransportCommand.PlayPause,
                ScreenTransportCommand.Back,
                ScreenTransportCommand.Forward,
                ScreenTransportCommand.Previous,
                ScreenTransportCommand.Next,
                ScreenTransportCommand.SeekTo(93_000),
            ),
            commands.map { it.second },
        )
        assertTrue(commands.all { it.first == "pc1" })
        assertTrue(seeks.isEmpty())
    }

    @Test
    fun `disconnect on the page reaches the phone, for the screen that pressed it, and is no play control`() {
        val left = mutableListOf<String>()
        link.onDisconnect = left::add

        assertEquals(Http.OK, get("/screen/do?key=k3y&id=pc1&action=disconnect&tab=t1").status)

        assertEquals(listOf("pc1"), left)
        assertTrue(commands.isEmpty())
    }

    @Test
    fun `play with nothing loaded on the phone starts the queue's current item, and with something loaded plays it`() {
        val idle = get("/screen/do?key=k3y&id=pc1&action=playpause&tab=t1")
        link.nowPlaying = NowPlaying("Peep Show", null, playing = false, onScreen = null)
        val loaded = get("/screen/do?key=k3y&id=pc1&action=playpause&tab=t1")

        assertEquals(listOf(Http.OK, Http.OK), listOf(idle.status, loaded.status))
        assertEquals("the queue was asked to start its current item", 1, queue.started)
        assertEquals(listOf(ScreenTransportCommand.PlayPause), commands.map { it.second })
    }

    @Test
    fun `play with nothing loaded and nothing in the queue says so`() {
        queue.startRefusal = "📭 the queue on the phone is empty"

        val reply = get("/screen/do?key=k3y&id=pc1&action=playpause&tab=t1")

        assertEquals(Http.CLIENT_ERROR, reply.status)
        assertTrue(reply.text(), reply.text().contains("📭 the queue on the phone is empty"))
        assertTrue(commands.isEmpty())
    }

    @Test
    fun `a seek in the video playing on this screen goes where the old seek bar's did, by the new call and the old`() {
        assertEquals(Http.OK, get("/screen/do?key=k3y&id=pc1&action=seek&pos=5000&here=1").status)
        assertEquals(Http.OK, get("/screen/seek?key=k3y&id=pc1&pos=6000").status)

        assertEquals(listOf("pc1" to 5_000L, "pc1" to 6_000L), seeks)
        assertTrue(commands.isEmpty())
    }

    @Test
    fun `a command the page cannot have meant is refused, says why, and nothing happens`() {
        val refused = listOf(
            "/screen/do?key=k3y&id=pc1",
            "/screen/do?key=k3y&id=pc1&action=dance",
            "/screen/do?key=k3y&id=pc1&action=seek&pos=soon",
            "/screen/do?key=k3y&id=pc1&action=seek&pos=-1",
            "/screen/do?key=k3y&id=pc1&action=row&row=x&item=a",
            "/screen/do?key=k3y&id=pc1&action=row&row=-2&item=a",
            "/screen/do?key=k3y&id=pc1&action=row&row=4",
            "/screen/do?key=k3y&action=next",
        ).map { get(it) }

        assertTrue(refused.map { it.status }.toString(), refused.all { it.status == Http.CLIENT_ERROR })
        assertTrue(refused[1].text(), refused[1].text().contains("⚠️ no such action: dance"))
        assertTrue(commands.isEmpty() && seeks.isEmpty() && queue.played.isEmpty())
    }

    @Test
    fun `a command from a screen that never said hello is answered as any other and does nothing`() {
        val real = get("/screen/do?key=k3y&id=pc1&action=next")
        val stranger = get("/screen/do?key=k3y&id=stranger&action=next")

        assertEquals(real.status, stranger.status)
        assertEquals(real.text(), stranger.text())
        assertEquals(listOf("pc1"), commands.map { it.first })
    }

    @Test
    fun `a screen that said goodbye is refused a command as it is a queue read, and nothing happens`() {
        get("/screen/bye?key=k3y&id=pc1&tab=t1")

        val control = get("/screen/do?key=k3y&id=pc1&action=next&tab=t1")
        val row = get("/screen/do?key=k3y&id=pc1&action=row&row=4&item=id4&tab=t1")
        val read = get("/screen/queue?key=k3y&id=pc1&tab=t1")

        assertEquals(listOf(Http.CLIENT_ERROR, Http.CLIENT_ERROR), listOf(control.status, row.status))
        assertEquals(read.text(), control.text())
        assertTrue(control.text(), control.text().contains("⚠️ say hello first"))
        assertTrue("acted after goodbye: $commands ${queue.played}", commands.isEmpty() && queue.played.isEmpty())
    }

    @Test
    fun `an older tab of the screen is told it was replaced and its commands and reads are not used`() {
        get("/screen/hello?key=k3y&name=PC&id=pc1&tab=t2")

        assertEquals(Http.CONFLICT, get("/screen/do?key=k3y&id=pc1&action=next&tab=t1").status)
        assertEquals(Http.CONFLICT, get("/screen/queue?key=k3y&id=pc1&tab=t1").status)
        assertTrue(commands.isEmpty())
        assertTrue(queue.asked.isEmpty())
    }

    @Test
    fun `a tapped queue row asks the phone's queue to play that row, naming its item`() {
        assertEquals(Http.OK, get("/screen/do?key=k3y&id=pc1&action=row&row=4120&item=abc_123").status)

        assertEquals(listOf(4_120 to "abc_123"), queue.played)
        assertTrue(commands.isEmpty())
    }

    @Test
    fun `a row the queue no longer has is refused with the queue's words, so the page fetches again`() {
        queue.refusal = "that item is no longer in the queue"

        val reply = get("/screen/do?key=k3y&id=pc1&action=row&row=9&item=gone")

        assertEquals(Http.NOT_FOUND, reply.status)
        assertTrue(reply.text(), reply.text().contains("⚠️ that item is no longer in the queue"))
    }

    @Test
    fun `the queue is read a page at a time around what plays, or from a row, never whole`() {
        val around = get("/screen/queue?key=k3y&id=pc1").text()
        get("/screen/queue?key=k3y&id=pc1&from=100&count=500")
        get("/screen/queue?key=k3y&id=pc1&from=40&count=0")

        assertEquals(listOf<Pair<Int?, Int>>(null to 40, 100 to 100, 40 to 1), queue.asked)
        assertTrue(around, around.startsWith("""{"version":7,"total":6869,"current":3,"from":2,"rows":["""))
        assertTrue(around, around.contains(""""key":"id3","pos":3,"title":"Title \"3\"""""))
        assertTrue(around, around.contains(""""facts":["📺 Channel 3","👁️ 1.2K views"]"""))
        assertTrue(around, around.contains(""""played":"played","current":false"""))
        assertTrue(around, around.contains(""""played":"unplayed","current":true"""))
        assertTrue(around, around.contains(""""thumb":"https://i.ytimg.com/vi/id3/hqdefault.jpg","blur":false"""))
        assertTrue(around, around.contains(""""thumb":"https://i.ytimg.com/vi/id2/hqdefault.jpg","blur":true"""))
    }

    @Test
    fun `a queue read with a bad start or from a screen that has not said hello is refused`() {
        assertEquals(Http.CLIENT_ERROR, get("/screen/queue?key=k3y&id=pc1&from=-3").status)
        assertEquals(Http.CLIENT_ERROR, get("/screen/queue?key=k3y&id=pc1&from=top").status)
        val stranger = get("/screen/queue?key=k3y&id=stranger")

        assertEquals(Http.CLIENT_ERROR, stranger.status)
        assertTrue(stranger.text(), stranger.text().contains("say hello first"))
        assertTrue(queue.asked.isEmpty())
    }

    @Test
    fun `hello says the phone offers its queue and play controls, and every state reply carries the queue's version`() {
        val hello = link.get("/screen/hello?key=k3y&name=PC&id=pc2").text()
        val before = get("/screen/state?key=k3y&id=pc2&pos=0").text()
        queue.version = 8
        queue.coming = true
        val after = get("/screen/state?key=k3y&id=pc2&pos=0").text()

        assertTrue(hello, hello.contains(""""can":{"queue":true,"control":true}"""))
        assertTrue(before, before.endsWith(""""coming":false,"queue":7}"""))
        assertTrue(after, after.endsWith(""""coming":true,"queue":8}"""))
    }

    @Test
    fun `the Pi offers no queue and no play controls yet, and says so, while its own seek bar still works`() {
        val hello = pi.get("/screen/hello?name=TV&id=tv1").text()

        val next = pi.get("/screen/do?id=tv1&action=next")
        val row = pi.get("/screen/do?id=tv1&action=row&row=1&item=a")
        val rows = pi.get("/screen/queue?id=tv1")
        val seek = pi.get("/screen/do?id=tv1&action=seek&pos=4000&here=1")

        assertTrue(hello, hello.contains(""""can":{"queue":false,"control":false}"""))
        assertTrue(pi.get("/screen/state?id=tv1&pos=0").text().endsWith(""""queue":null}"""))
        assertEquals(Http.CLIENT_ERROR, next.status)
        assertTrue(next.text(), next.text().contains("⚠️ no play controls on the pi yet"))
        assertEquals(Http.CLIENT_ERROR, row.status)
        assertTrue(row.text(), row.text().contains("⚠️ no queue to show on this host yet"))
        assertEquals(Http.CLIENT_ERROR, rows.status)
        assertTrue(rows.text(), rows.text().contains("⚠️ no queue to show on this host yet"))
        assertEquals(Http.OK, seek.status)
        assertEquals(listOf("tv1" to 4_000L), seeks)
    }

    @Test
    fun `what the phone plays carries where it is now, moving while it plays and still while paused`() {
        link.nowPlaying = NowPlaying(
            "Peep Show",
            "Channel 4",
            playing = true,
            onScreen = null,
            positionMs = 60_000,
            durationMs = 61_500,
            atMs = now,
            speed = 1.5f,
        )
        now += 400
        val moving = get("/screen/state?key=k3y&id=pc1&pos=0").text()
        now += 10_000
        val capped = get("/screen/state?key=k3y&id=pc1&pos=0").text()
        link.nowPlaying = link.nowPlaying?.copy(playing = false, positionMs = 30_000, atMs = now)
        now += 5_000
        val paused = get("/screen/state?key=k3y&id=pc1&pos=0").text()

        assertTrue(moving, moving.contains(""""pos":60600,"dur":61500"""))
        assertTrue(capped, capped.contains(""""pos":61500,"dur":61500"""))
        assertTrue(paused, paused.contains(""""pos":30000,"dur":61500"""))
    }

    @Test
    fun `the first command from a page is proved once, and a seek in the video does not count`() {
        get("/screen/do?key=k3y&id=pc1&action=seek&pos=5&here=1")
        assertTrue(proved.isEmpty())

        get("/screen/do?key=k3y&id=pc1&action=next")
        get("/screen/do?key=k3y&id=pc1&action=back")

        assertEquals(listOf(FirstUses.Feature.SCREEN_PAGE_COMMAND), proved.map { it.feature })
        assertTrue(proved.single().inputs, proved.single().inputs.contains("next in the queue"))
    }

    @Test
    fun `each play control runs on the transport's matching call`() {
        val calls = mutableListOf<String>()
        val transport = object : ScreenTransport {
            override fun playPause() {
                calls += "playPause"
            }

            override fun back() {
                calls += "back"
            }

            override fun forward() {
                calls += "forward"
            }

            override fun seekTo(positionMs: Long) {
                calls += "seekTo $positionMs"
            }

            override fun skip(next: Boolean) {
                calls += "skip next=$next"
            }
        }

        listOf(
            ScreenTransportCommand.PlayPause,
            ScreenTransportCommand.Back,
            ScreenTransportCommand.Forward,
            ScreenTransportCommand.Previous,
            ScreenTransportCommand.Next,
            ScreenTransportCommand.SeekTo(42),
        ).forEach { it.runOn(transport) }

        assertEquals(
            listOf("playPause", "back", "forward", "skip next=false", "skip next=true", "seekTo 42"),
            calls,
        )
    }
}
