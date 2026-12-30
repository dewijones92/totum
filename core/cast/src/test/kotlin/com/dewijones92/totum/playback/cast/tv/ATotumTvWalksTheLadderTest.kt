package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.CastStreamServer
import com.dewijones92.totum.playback.cast.FakeAudioEngine
import com.dewijones92.totum.playback.cast.FakeCastHost
import com.dewijones92.totum.playback.cast.FakeCastTv
import com.dewijones92.totum.playback.cast.WantedThere
import com.dewijones92.totum.playback.cast.control.CanPlay
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.DecodedBy
import com.dewijones92.totum.playback.cast.control.OriginalFirst
import com.dewijones92.totum.playback.cast.control.Sounds
import com.dewijones92.totum.playback.cast.control.runSuspend
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

/** The phone's server, its walker and the real link to a real receiver. Only the TV's player is pretended. */
class ATotumTvWalksTheLadderTest {
    private val home = TvBesideAPhone()
    private val player = home.player
    private val port = TestPorts.free()
    private val dir = Files.createTempDirectory("totum-tv-ladder").toFile()
    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { false },
        host = FakeCastHost("http://127.0.0.1:$port"),
        tvs = FakeCastTv(),
        tools = null,
        port = port,
        later = { _, _ -> },
    )
    private val ended = CopyOnWriteArrayList<Boolean>()

    @After
    fun tidy() {
        server.stopAll()
        home.close()
        dir.deleteRecursively()
    }

    private fun tvThatDecodes(vararg sounds: String): CastControl {
        player.plays = CanPlay(
            picture = listOf(CanPlay.Picture("video/hevc", DecodedBy.HARDWARE)),
            sound = sounds.map { CanPlay.Sound(it) },
        )
        home.pair()
        val tv = home.control()
        assertTrue(tv.whyUnreachable, runSuspend { tv.reachable() })
        return OriginalFirst("A test TV", tv).apply { onEnded = { ended += it } }
    }

    /** [sound] is as long as the name that it takes the place of. */
    private fun filmWith(sound: String, name: String = sound): File {
        val made = checkNotNull(javaClass.getResourceAsStream("/cast/hevc-audio-first.mkv")).use { it.readBytes() }
        val bytes = String(made, Charsets.ISO_8859_1).replace("A_AAC", sound).toByteArray(Charsets.ISO_8859_1)
        return File(dir, "$name.mkv").apply { writeBytes(bytes) }
    }

    /** The end of the first address that the TV is given for it. */
    private fun CastControl.isSent(film: File): String {
        player.lastLoad = null
        val item = CastItem(film.name, film.path, durationMs = 9_000)
        load(checkNotNull(server.walk(WantedThere(item, TV_ID, format, this)).load("A film", startAtMs = 0)))
        eventually("the TV is sent something") { player.lastLoad != null }
        return player.lastLoad!!.url.substringAfterLast('/')
    }

    private fun theTvIsSent(ending: String) =
        eventually("the TV is sent $ending") { player.lastLoad!!.url.endsWith("/$ending") }

    private fun theTvFails(why: TvFailure.Kind) =
        player.becomes(TvPlayerNow(load = player.lastLoad!!.load, failure = TvFailure(why)))

    private fun CastControl.playsOn() {
        player.becomes(player.state.copy(playing = true, positionMs = 3_000))
        eventually("the phone sees it play") { reading()?.positionMs == 3_000L }
    }

    @Test
    fun `a sound that it decodes goes as it is, and another one goes converted`() {
        val tv = tvThatDecodes(Sounds.DTS)

        assertEquals("original.mkv", tv.isSent(filmWith("A_DTS")))
        assertEquals("manifest.mpd", tv.isSent(filmWith("A_AC3")))
    }

    @Test
    fun `an original that it refuses is followed by the pieces, and those go first for every film of its kind`() {
        val tv = tvThatDecodes(Sounds.AAC, Sounds.AC3)
        val film = filmWith("A_AAC")

        assertEquals("original.mkv", tv.isSent(film))
        theTvFails(TvFailure.Kind.DECODER)
        theTvIsSent("manifest.mpd")
        tv.playsOn()

        assertEquals("manifest.mpd", tv.isSent(film))
        assertEquals("another film of that kind", "manifest.mpd", tv.isSent(filmWith("A_AAC", name = "Another film")))
        assertEquals("another kind of file is asked afresh", "original.mkv", tv.isSent(filmWith("A_AC3")))
        assertEquals(emptyList<Boolean>(), ended.toList())
    }

    @Test
    fun `a file that is gone ends it at once and is no refusal`() {
        val tv = tvThatDecodes(Sounds.AAC)
        val film = filmWith("A_AAC")
        assertEquals("original.mkv", tv.isSent(film))
        assertTrue(film.delete())

        theTvFails(TvFailure.Kind.BROKE_OFF)

        eventually("the end is told") { ended.toList() == listOf(true) }
        assertEquals(Reason.FILE_IS_GONE, tv.whyFailed?.reason)
        assertTrue(player.lastLoad!!.url.endsWith("/original.mkv"))
        assertEquals("nothing was held against it", "original.mkv", tv.isSent(filmWith("A_AAC")))
    }

    @Test
    fun `Totum TV that could not open on the screen refused nothing, so no other way is tried`() {
        val tv = tvThatDecodes(Sounds.AAC)
        assertEquals("original.mkv", tv.isSent(filmWith("A_AAC")))

        theTvFails(TvFailure.Kind.NOT_ON_SCREEN)

        eventually("the end is told") { ended.toList() == listOf(true) }
        assertEquals("the TV did not let Totum TV open by itself", tv.whyFailed?.why)
        assertTrue(player.lastLoad!!.url.endsWith("/original.mkv"))
    }

    @Test
    fun `what it can play of a film is asked for last, and then it ends once`() {
        val tv = tvThatDecodes(Sounds.AAC)
        player.refuses = TvFailure(TvFailure.Kind.SOUND, "TrueHD")

        tv.isSent(filmWith("A_MLP"))

        eventually("the end is told") { ended.isNotEmpty() }
        assertEquals(listOf(true), ended.toList())
        assertTrue("the last way", player.lastLoad!!.playWhatYouCan)
        assertTrue(player.lastLoad!!.url, player.lastLoad!!.url.endsWith("/original.mkv"))
        assertEquals(Reason.EVERY_WAY_WAS_REFUSED, tv.whyFailed?.reason)
    }
}
