package com.dewijones92.totum.tv

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.ScreenReport
import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.control.CannotPlay.Part
import com.dewijones92.totum.playback.cast.control.CannotPlay.Why
import com.dewijones92.totum.playback.cast.control.Says
import com.dewijones92.totum.playback.cast.tv.PretendPhone
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import com.dewijones92.totum.playback.cast.tv.TvWire
import com.dewijones92.totum.playback.cast.tv.eventually
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EveryFilmIsSeenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val home by lazy { (instrumentation.targetContext.applicationContext as TvApp).home }
    private val calls = TvCalls("127.0.0.1", TvWire.PORT)
    private val films = FilmForTheTv.all()
    private lateinit var scenario: ActivityScenario<TvActivity>
    private lateinit var tvId: String
    private val phone = PretendPhone(
        id = "a-test-phone",
        name = "A test phone",
        tvId = { tvId },
        streams = films.associate { film -> "/p/$film" to { film.bytes } },
    )
    private var number = 0L

    @Before
    fun open() {
        scenario = ActivityScenario.launch(TvActivity::class.java)
        eventually("the TV answers at its port", SLOW_MS) { calls.about() is TvAnswer.Yes }
        tvId = (calls.about() as TvAnswer.Yes).value.id
        home.receiver.forgetEverything()
        eventually("it waits for a phone") { home.face is TvFace.Waiting }
        val asked = (calls.startPairing(phone.id, phone.name) as TvAnswer.Yes).value
        eventually("the PIN is on the screen") { pin() != null }
        phone.connect(calls, (calls.finishPairing(asked, phone.id, pin()!!) as TvAnswer.Yes).value)
    }

    @After
    fun close() {
        home.receiver.leave()
        phone.gone()
        scenario.close()
    }

    private fun pin(): String? = ((home.face as? TvFace.Pairing)?.shown as? TvPairingShown.Pin)?.pin

    private fun report(): ScreenReport? = phone.last?.takeIf { it.load == number }

    private fun state() = phone.last

    private fun load(film: FilmForTheTv, anyway: Boolean = false) =
        phone.load(++number, "/p/$film", title = "$film", anyway = anyway)

    private fun decoderFor(film: FilmForTheTv, bits: Int? = null): Says =
        home.player.canPlay()!!.picture(film.picture, bits = bits)

    private fun isSeen() {
        eventually("it starts") { report().let { it?.playing == true || it?.error != null } }
        assertEquals("the phone hears no error", null, report()?.error)
        eventually("it is red") { onTheScreen() == Shows.RED }
        eventually("then blue") { onTheScreen() == Shows.BLUE }
    }

    @Test
    fun everyFilmTheTvSaysItPlaysShowsBothItsColours() {
        val playable = films.filter { decoderFor(it, it.bits) is Says.Yes }
        assertTrue("$playable", playable.map { it.picture }.containsAll(EVERY_TV))

        forEachTelling(playable, ::state) { film ->
            load(film)
            isSeen()
            assertEquals(emptyList<CannotPlay>(), report()?.cannot)
        }
    }

    @Test
    fun aPictureTheTvHasNoDecoderForIsNamedToThePhoneAndItsSoundPlaysWhenAsked() {
        val unseen = films.filter { decoderFor(it) == Says.No }
        assertTrue("this Android is older than AV1", unseen.any { it.picture == "video/av01" })

        forEachTelling(unseen, ::state) { film ->
            load(film)
            eventually("the phone hears what is missing") { report()?.error != null }
            assertEquals(TvFailure.Kind.PICTURE, TvFailure.read(report()!!.error!!).kind)
            val missing = report()!!.cannot.single()
            assertEquals(listOf(Part.PICTURE, Why.NO_DECODER, film.picture), missing.run { listOf(part, why, kind) })

            load(film, anyway = true)
            eventually("its sound plays") { report()?.run { playing && positionMs > 1_000 } == true }
            assertEquals(null, report()!!.error)
            assertEquals(missing, report()!!.cannot.single())
        }
        shot("tv-only-the-sound")
    }

    @Test
    fun aPictureTooDeepForTheTvIsSeenOrSaid() =
        forEachTelling(films.filter { it.bits > 8 && decoderFor(it, it.bits) == Says.No }, ::state) { film ->
            load(film)

            eventually("the phone hears of it") {
                report()?.cannot.orEmpty().any { it.part == Part.PICTURE && it.kind == film.picture }
            }

            val said = report()!!.cannot.single()
            if (decoderFor(film) != Says.No) assertEquals(film.bits, said.bits)
        }

    private companion object {
        val EVERY_TV = listOf("video/avc", "video/hevc", "video/x-vnd.on2.vp8", "video/x-vnd.on2.vp9", "video/mp4v-es")
    }
}
