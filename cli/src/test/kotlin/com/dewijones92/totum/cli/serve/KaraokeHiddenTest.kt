package com.dewijones92.totum.cli.serve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

/** Made-up songs and a made-up page. */
class KaraokeHiddenTest {

    @Test
    fun `a song has one short name in every way that its id is written, and another song has another`() {
        val said = listOf(
            "karaoke:wool-lamp",
            "TV|karaoke:wool-lamp",
            "/cache/3-TV_karaoke_wool-lamp/1.m4s",
            "karaoke%3Awool-lamp",
            "https://karaoke.totum.invalid/wool-lamp",
            "Karaoke(song=KaraokeSongId(value=wool-lamp))",
        ).map(KaraokeHidden::hide)

        said.forEach { assertFalse(it, "wool-lamp" in it) }
        val shortName = said.first().removePrefix("karaoke:")
        said.forEach { assertTrue("$it has not $shortName", shortName in it) }
        assertNotEquals(said.first(), KaraokeHidden.hide("karaoke:tin-boat"))
    }

    @Test
    fun `a page's host goes with all that follows it, also out of an error, and the rest of the line stays`() {
        KaraokeHidden.host("Lamps.example")
        val error = UnknownHostException("Unable to resolve host \"lamps.example\"")

        assertEquals(
            "[cast] opened ${KaraokeHidden.PAGE} in 5ms",
            logLine("cast", "opened https://lamps.example:8443/sing/songs/r7/wool-lamp.mp4?x=1 in 5ms", null),
        )
        assertFalse("lamps" in logLine("cast", "not opened", error))
        assertFalse("wool-lamp" in KaraokeHidden.hide("/y?from=https%3A%2F%2Flamps.example%2Fsing%2Fwool-lamp.mp4"))
    }

    @Test
    fun `a name below the page's own goes too, and a name that only ends like it stays`() {
        KaraokeHidden.host("drums.example")
        val page = KaraokeHidden.PAGE

        assertEquals("from $page", KaraokeHidden.hide("from https://files.new.drums.example/sing/wool-drum.mp4"))
        listOf("drums.example/sing", "new.drums.example/sing").forEach {
            assertEquals("""{"why":"gone\n$page"}""", KaraokeHidden.hide("""{"why":"gone\n$it"}"""))
        }
        listOf("https://humdrums.example/a.mp3", "https://my-drums.example/a.mp3").forEach {
            assertEquals(it, KaraokeHidden.hide(it))
        }
    }

    @Test
    fun `a very long line with a dot after each letter is read to its end`() {
        KaraokeHidden.host("flutes.example")
        val long = "a.".repeat(50_000)

        assertEquals("${long}elsewhere.test", KaraokeHidden.hide("${long}elsewhere.test"))
        assertEquals("$long ${KaraokeHidden.PAGE}", KaraokeHidden.hide("$long ${long}flutes.example/sing"))
    }

    @Test
    fun `what nobody caught in a thread is told with its place in the code, and without the song or its page`() {
        KaraokeHidden.host("kites.example")
        val said = mutableListOf<String>()
        val thread = Thread({ error("no kites.example/sing/wool-kite.mp3 for karaoke:wool-kite") }, "a player")

        thread.uncaughtExceptionHandler = logsWhatNobodyCaught(said::add)
        thread.start()
        thread.join()

        val line = said.single()
        assertTrue(line, line.startsWith("[crash] nobody caught this in a player: ") && "KaraokeHiddenTest" in line)
        assertFalse(line, "kites" in line || "wool-kite" in line)
    }

    @Test
    fun `a line about anything else is as it was`() {
        val line = "bar: playing 0/2 karaoke night, episode 3 from https://example.com/a.mp3"

        assertEquals("[targets] $line", logLine("targets", line, null))
    }
}
