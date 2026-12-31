package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.playback.cast.control.UpnpFault
import com.dewijones92.totum.playback.cast.tv.PretendHome
import com.dewijones92.totum.playback.cast.tv.PretendPhone
import com.dewijones92.totum.playback.cast.tv.TV_ID
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvFrom
import com.dewijones92.totum.playback.cast.tv.TvKey
import com.dewijones92.totum.playback.cast.tv.TvPairing
import com.dewijones92.totum.playback.cast.tv.TvRefusal
import com.dewijones92.totum.playback.cast.tv.eventually
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtherAppsPlayHereTest {
    private val tv = TvAmongOtherApps(FRIEND)
    private val friend = AnotherDevice(FRIEND, tv)
    private val stranger = AnotherDevice(STRANGER, tv)
    private val asked = Sender(STRANGER, "TestCaster")
    private val phone = PretendPhone("phone-1", "A phone", { TV_ID })

    @After
    fun close() {
        tv.close()
        phone.gone()
    }

    private fun refusal(work: () -> Unit): Int? = try {
        work()
        null
    } catch (e: UpnpFault) {
        e.code
    }

    private fun aPhoneComes() {
        val calls = TvCalls("127.0.0.1", tv.ownPort)
        val pin = (calls.startPairing(phone.id, phone.name) as TvAnswer.Yes).value
        val secret = (calls.finishPairing(pin, phone.id, TvAmongOtherApps.PIN) as TvAnswer.Yes).value
        phone.connect(calls, secret)
    }

    private fun aPhoneIsPaired() {
        val calls = TvCalls("127.0.0.1", tv.ownPort)
        val pin = (calls.startPairing(phone.id, phone.name) as TvAnswer.Yes).value
        assertTrue(calls.finishPairing(pin, phone.id, TvAmongOtherApps.PIN) is TvAnswer.Yes)
        tv.later(TvPairing.NOTE_LASTS_MS)
    }

    private fun answer(yes: Boolean) = tv.receiver.others.answer(asked, yes)

    @Test
    fun `forgetting everything ends every phone and every other app, and stops what plays`() {
        aPhoneIsPaired()
        friend.plays()
        assertEquals(phone.name, tv.pairedPhone())

        tv.receiver.forgetEverything()

        assertEquals(emptyList<Sender>(), tv.senders.allowed())
        assertNull(tv.pairedPhone())
        assertEquals("stop", tv.player.told.last())
        assertEquals(TvFace.Waiting("A test TV"), tv.face)
    }

    @Test
    fun `an allowed device plays at once, and the TV says what and from whom`() {
        friend.plays()

        val load = tv.player.lastLoad!!
        assertEquals(AnotherDevice.FILM, load.url)
        assertEquals("video/mp4", load.mime)
        assertTrue(load.anyAddress && load.play)
        assertTrue("nobody can convert it for this device", load.playWhatYouCan)
        val face = tv.face as TvFace.Playing
        assertEquals("A test film", face.title)
        assertEquals(TvFrom.ANOTHER_APP, face.from)
        assertEquals("PLAYING", friend.state)
    }

    private fun aPausedSongFromHome(home: PretendHome) {
        aPhoneIsPaired()
        val calls = TvCalls("127.0.0.1", tv.ownPort)
        val proved = (calls.askForHome(phone.id, tv.pairedSecret()) as TvAnswer.Yes).value
        assertEquals(TvAnswer.Yes(Unit), calls.giveHome(proved, home.key))
        eventually("the TV calls home") { home.isHere }
        home.plays(1)
        eventually("it plays") { fromHome?.now?.playing == true }
        home.send("""{"do":"pause"}""")
        eventually("it is paused") { fromHome?.now?.playing == false }
    }

    private val fromHome get() = (tv.face as? TvFace.Playing)?.takeIf { it.from == TvFrom.HOME }

    @Test
    fun `a stranger is asked about over a paused song from home, and the song is back after a no`() {
        PretendHome().use { home ->
            aPausedSongFromHome(home)

            stranger.plays()
            assertEquals(TvFace.Asking(asked), tv.face)
            assertTrue(tv.receiver.leave())

            assertEquals(false, fromHome?.now?.playing)
            assertTrue("nobody left home", home.isHere)
        }
    }

    @Test
    fun `a stranger that gets a yes over a paused song from home plays`() = PretendHome().use { home ->
        aPausedSongFromHome(home)

        stranger.plays()
        answer(yes = true)

        assertEquals(TvFrom.ANOTHER_APP, (tv.face as? TvFace.Playing)?.from)
    }

    @Test
    fun `a stranger is asked about, and nothing is fetched before the yes`() {
        stranger.plays()

        assertEquals(TvFace.Asking(asked), tv.face)
        assertNull(tv.player.lastLoad)
        assertEquals("TRANSITIONING", stranger.state)

        answer(yes = true)
        assertEquals(AnotherDevice.FILM, tv.player.lastLoad?.url)
        assertEquals("PLAYING", stranger.state)

        stranger.sends("http://203.0.113.7/second.mp4")
        assertTrue("it is not asked about again", tv.face is TvFace.Ready)
        assertTrue(asked in tv.senders.allowed())
    }

    @Test
    fun `a no plays nothing, and the same device is not asked about again for two minutes`() {
        stranger.plays()
        answer(yes = false)

        assertTrue(tv.face is TvFace.Waiting)
        assertEquals(Refusal.NOT_AUTHORIZED.code, refusal { stranger.sends() })
        assertNull(tv.player.lastLoad)

        tv.later(Questions.QUIET_MS)
        stranger.sends()
        assertEquals(TvFace.Asking(asked), tv.face)
        assertFalse(asked in tv.senders.allowed())
    }

    @Test
    fun `nobody answers for two minutes, so it is not allowed`() {
        stranger.plays()

        tv.later(Questions.ASKS_MS)

        assertTrue(tv.face is TvFace.Waiting)
        assertEquals("STOPPED", stranger.state)
        assertNull(tv.player.lastLoad)
        assertEquals("no second question", Refusal.NOT_AUTHORIZED.code, refusal { stranger.sends() })

        tv.later(Questions.QUIET_MS)
        stranger.sends()
        assertEquals(TvFace.Asking(asked), tv.face)
    }

    @Test
    fun `sending again while it is asked does not make the question last longer`() {
        stranger.plays()
        tv.later(Questions.ASKS_MS - 1_000)
        stranger.plays()

        tv.later(1_000)

        assertTrue(tv.face is TvFace.Waiting)
    }

    @Test
    fun `stopping and sending again while it is asked does not make the question last longer either`() {
        stranger.plays()
        tv.later(Questions.ASKS_MS - 1_000)
        stranger.transport("Stop")
        stranger.plays()
        assertEquals(TvFace.Asking(asked), tv.face)

        tv.later(1_000)

        assertTrue(tv.face is TvFace.Waiting)
        assertEquals(Refusal.NOT_AUTHORIZED.code, refusal { stranger.sends() })
    }

    @Test
    fun `a question taken back is over after its two minutes, and a new one has its whole time after a rest`() {
        stranger.plays()
        tv.later(Questions.ASKS_MS - 1_000)
        stranger.transport("Stop")
        tv.later(1_000)
        assertEquals(Refusal.NOT_AUTHORIZED.code, refusal { stranger.sends() })

        tv.later(Questions.QUIET_MS)
        stranger.sends()
        tv.later(Questions.ASKS_MS - 1_000)

        assertEquals(TvFace.Asking(asked), tv.face)
    }

    @Test
    fun `the time on the TV goes on while it plays`() {
        friend.plays()
        tv.player.state = tv.player.state.copy(positionMs = 42_000)

        tv.later(1_000)

        assertEquals(42_000L, (tv.face as TvFace.Playing).now.positionMs)
    }

    @Test
    fun `moving a film that has ended puts the player away, and the film starts from there`() {
        friend.plays()
        tv.player.becomes(tv.player.state.copy(playing = false, ended = true))

        friend.transport("Seek", "Unit" to "REL_TIME", "Target" to "0:01:00")

        assertEquals("stop", tv.player.told.last())
        assertEquals("STOPPED", friend.state)
        friend.transport("Play", "Speed" to "1")
        assertEquals(60_000L, tv.player.lastLoad?.positionMs)
    }

    @Test
    fun `Back is a no`() {
        stranger.plays()

        assertTrue(tv.receiver.leave())

        assertTrue(tv.face is TvFace.Waiting)
        assertEquals(Refusal.NOT_AUTHORIZED.code, refusal { stranger.sends() })
    }

    @Test
    fun `a stranger interrupts neither a film nor another question`() {
        friend.plays()
        assertEquals(Refusal.LOCKED.code, refusal { stranger.sends() })
        assertEquals("PLAYING", friend.state)

        friend.transport("Stop")
        stranger.sends()
        assertEquals(Refusal.LOCKED.code, refusal { AnotherDevice("127.0.0.4", tv).sends() })
        assertEquals(TvFace.Asking(asked), tv.face)
    }

    @Test
    fun `a stranger can neither pause, move nor stop a film, nor change how loud it is`() {
        friend.plays()

        val tries = listOf(
            { stranger.transport("Pause") },
            { stranger.transport("Seek", "Unit" to "REL_TIME", "Target" to "0:01:00") },
            { stranger.transport("Stop") },
            { stranger.rendering("SetVolume", "DesiredVolume" to "99") },
        )

        tries.forEach { assertEquals(Refusal.NOT_AUTHORIZED.code, refusal { it() }) }
        assertEquals("PLAYING", friend.state)
        assertEquals(30, tv.player.state.volumePercent)
    }

    @Test
    fun `only the device that sent it hears what it is`() {
        friend.plays()

        assertEquals(AnotherDevice.FILM, friend.transport("GetPositionInfo")["TrackURI"])
        val heard = stranger.transport("GetPositionInfo") + stranger.transport("GetMediaInfo")
        assertFalse("$heard", heard.values.any { "film" in it })
    }

    @Test
    fun `a Totum phone comes first, and a film from another app gives way to it`() {
        friend.plays()
        friend.transport("Stop")
        aPhoneComes()

        assertEquals(Refusal.LOCKED.code, refusal { friend.sends() })
        eventually("the phone has the TV") { tv.face == TvFace.Ready("A phone") }
        assertEquals("NO_MEDIA_PRESENT", friend.state)

        tv.receiver.leave()
        eventually("the TV is free again") { tv.face is TvFace.Waiting }
        friend.plays()
        assertEquals("PLAYING", friend.state)
    }

    @Test
    fun `a phone that is paired already takes the TV from another app`() {
        aPhoneComes()
        val secret = tv.pairedSecret()
        tv.receiver.leave()
        eventually("the TV is free") { tv.face is TvFace.Waiting }
        friend.plays()

        phone.connect(TvCalls("127.0.0.1", tv.ownPort), secret)

        eventually("the phone has the TV") { tv.face == TvFace.Ready("A phone") }
        val told = tv.player.told
        assertTrue("$told", told.lastIndexOf("stop") > told.indexOfLast { "load" in it })
        phone.load(1, "/c/token/song.m4a")
        eventually("the phone's own plays") { tv.player.lastLoad?.anyAddress == false }
    }

    @Test
    fun `no PIN is put over a film from another app`() {
        friend.plays()

        val answer = TvCalls("127.0.0.1", tv.ownPort).startPairing("phone-1", "A phone")

        assertEquals(TvAnswer.No(TvRefusal.BUSY), answer)
    }

    @Test
    fun `what is no film or sound at a web address is refused, and says so to whoever is allowed`() {
        assertEquals(Refusal.ADDRESS.code, refusal { friend.sends("file:///data/secrets.mp4") })
        val said = (tv.face as TvFace.Playing).now.failure
        assertEquals(TvFailure.Kind.NOT_TAKEN, said?.kind)

        assertEquals(Refusal.TYPE.code, refusal { friend.sends("http://203.0.113.7/a.jpg", mime = "image/jpeg") })
        tv.later(OtherApps.RESTS_MS)
        assertTrue(tv.face is TvFace.Waiting)

        assertEquals(Refusal.ADDRESS.code, refusal { stranger.sends("content://media/1") })
        assertTrue("no question for that", tv.face is TvFace.Waiting)
        assertNull(tv.player.lastLoad)
    }

    @Test
    fun `what cannot be played stops with an error, and the TV keeps the reason for a while`() {
        tv.player.refuses = TvFailure(TvFailure.Kind.SOUND, "DTS")
        friend.plays()

        val info = friend.transport("GetTransportInfo")
        assertEquals("STOPPED" to "ERROR_OCCURRED", info["CurrentTransportState"] to info["CurrentTransportStatus"])
        assertEquals("DTS", (tv.face as TvFace.Playing).now.failure?.detail)

        tv.later(0)
        tv.later(OtherApps.RESTS_MS)
        assertTrue(tv.face is TvFace.Waiting)
    }

    @Test
    fun `forgetting a device stops what it plays, and it is asked about the next time`() {
        friend.plays()

        tv.receiver.others.forget(Sender(FRIEND, "An allowed device"))

        assertTrue(tv.face is TvFace.Waiting)
        assertEquals("stop", tv.player.told.last())
        friend.sends()
        assertEquals(FRIEND, (tv.face as TvFace.Asking).sender.address)
    }

    @Test
    fun `forgetting a device forgets a no as well`() {
        stranger.plays()
        answer(yes = false)

        tv.receiver.others.forget(asked)

        stranger.sends()
        assertEquals(TvFace.Asking(asked), tv.face)
    }

    @Test
    fun `the TV's own remote pauses, plays on and jumps`() {
        friend.plays()

        assertTrue(tv.receiver.press(TvKey.PLAY_PAUSE))
        assertEquals("PAUSED_PLAYBACK", friend.state)
        tv.receiver.press(TvKey.PLAY)
        tv.receiver.press(TvKey.FORWARD)

        assertEquals("PLAYING", friend.state)
        assertEquals("0:00:30", friend.transport("GetPositionInfo")["RelTime"])
    }

    private companion object {
        const val FRIEND = "127.0.0.2"
        const val STRANGER = "127.0.0.3"
    }
}
