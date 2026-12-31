package com.dewijones92.totum.playback.cast.tv

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ATvPlaysFromHomeTest {
    private val home = PretendHome()
    private val tv = TvBesideAPhone()
    private val phones = mutableListOf<PretendPhone>()

    @After
    fun close() {
        tv.close()
        phones.forEach(PretendPhone::gone)
        home.close()
    }

    private val calls get() = TvCalls("127.0.0.1", tv.tvPort)
    private val secret get() = tv.paired.secretFor(TV_ID)!!
    private val playing get() = tv.face as? TvFace.Playing

    private fun letIn(choice: StayChoice = StayChoice.MINE) {
        tv.pair(choice)
        val asked = (calls.askForHome("phone-1", secret) as TvAnswer.Yes).value
        assertEquals(TvAnswer.Yes(Unit), calls.giveHome(asked, home.key))
        eventually("the TV calls home") { home.isHere }
    }

    private fun callsAgainAfter(what: () -> Unit) {
        val before = home.tab
        what()
        eventually("it calls home again by itself") { home.tab != before && home.isHere }
    }

    private val asksOfTheRemote get() = home.asked.count { it.path.endsWith("/do") }
    private val greetings get() = home.asked.count { it.path.endsWith("/hello") }

    private fun homeIsSilent() {
        val before = greetings
        home.answersNothing = true
        eventually("the TV knows that home is silent") { greetings > before }
    }

    private fun phoneComes() = PretendPhone("phone-1", "A phone", { TV_ID }).also {
        phones += it
        it.connect(calls, secret)
    }

    private fun homePlays(number: Long = 1, positionMs: Long = 0) {
        home.plays(number, positionMs)
        eventually("what comes from home plays") { playing?.from == TvFrom.HOME && home.last?.load == number }
    }

    @Test
    fun `let in once, it plays from home with no phone there, also after it was off`() {
        letIn()
        callsAgainAfter { tv.isOffFor(hours = 1.0) }

        homePlays(number = 3, positionMs = 5_000)

        val load = tv.player.lastLoad!!
        assertEquals("${home.address}/fetch/tv/$TV_ID/c/home/3.mpd", load.url)
        assertEquals(home.token, load.home?.token)
        assertEquals(5_000L, load.positionMs)
        assertEquals("A song from home", playing!!.title)
        eventually("home hears that it plays") { home.last!!.playing }
    }

    @Test
    fun `the token is in the header and in nothing else that is said, sealed, shown or logged`() {
        letIn()
        homePlays()

        home.asked.forEach { call -> assertFalse(home.token in call.path + call.body?.let { String(it) }) }
        val load = tv.player.lastLoad!!
        val phone = tv.memory.phones().single()
        val said = listOf(load, load.home, phone, tv.face, phone.known).joinToString()
        assertFalse(said, home.token in said || home.address.removePrefix("http://") in phone.toString())
    }

    @Test
    fun `the remote asks home, and home stays in charge`() {
        letIn()
        homePlays()
        tv.player.told.clear()

        tv.receiver.press(TvKey.NEXT)
        eventually("home is asked") { asksOfTheRemote == 1 }
        assertEquals(emptyList<String>(), tv.player.told.toList())

        home.send("""{"do":"pause"}""")
        eventually("home pauses it") { home.last?.playing == false }
        tv.receiver.press(TvKey.PLAY)
        eventually("home is asked to play it on") { asksOfTheRemote == 2 }
        assertEquals(listOf("pause"), tv.player.told.toList())
    }

    @Test
    fun `the remote pauses at once and plays on, also while home is silent, and home hears of it`() {
        letIn()
        homePlays()
        val before = asksOfTheRemote

        tv.receiver.press(TvKey.PAUSE)
        assertEquals("pause", tv.player.told.last())
        eventually("home hears that it is paused") { home.last?.playing == false }
        tv.receiver.press(TvKey.PLAY)
        assertEquals("play", tv.player.told.last())
        eventually("home hears that it plays on") { home.last?.playing == true }
        assertEquals("home is not told to turn round what it may not know yet", before, asksOfTheRemote)

        homeIsSilent()
        tv.receiver.press(TvKey.PLAY_PAUSE)
        assertEquals("pause", tv.player.told.last())
        tv.receiver.press(TvKey.PLAY_PAUSE)
        assertEquals("play", tv.player.told.last())
    }

    @Test
    fun `what home paused is played on by the remote at once when home does not answer`() {
        letIn()
        homePlays()
        home.send("""{"do":"pause"}""")
        eventually("home pauses it") { home.last?.playing == false }
        homeIsSilent()

        tv.receiver.press(TvKey.PLAY)

        assertEquals("play", tv.player.told.last())
    }

    @Test
    fun `the place goes on being shown while home is silent`() {
        letIn()
        homePlays()
        homeIsSilent()

        tv.player.state = tv.player.state.copy(positionMs = 77_000)
        tv.receiver.tick()

        assertEquals(77_000L, playing?.now?.positionMs)
    }

    @Test
    fun `a phone that came stays while home goes on to its next song, and can play then`() {
        letIn()
        homePlays(number = 1)
        val phone = phoneComes()

        homePlays(number = 2)
        assertEquals("nobody said goodbye to the phone", 0L, phone.link.screen(TV_ID)!!.byeAtMs)

        phone.load(1, "/c/token/manifest.mpd")
        eventually("the phone plays") { playing?.from == TvFrom.PHONE && phone.last?.playing == true }
    }

    @Test
    fun `what a phone sends takes over, and what came from home waits at its place until home plays it on`() {
        letIn()
        homePlays(number = 1)
        val phone = phoneComes()
        assertEquals("a phone that only comes stops nothing", TvFrom.HOME, playing?.from)
        tv.player.becomes(tv.player.state.copy(positionMs = 42_000))

        phone.load(1, "/c/token/manifest.mpd")
        eventually("the phone plays") { playing?.from == TvFrom.PHONE && phone.last?.playing == true }
        eventually("home hears that it waits") {
            home.last.let { it?.load == 1L && !it.playing && it.positionMs == 42_000L }
        }
        assertTrue("the phone hears of its own", phone.reports.none { it.positionMs == 42_000L })

        home.send("""{"do":"play"}""")
        eventually("home has the TV again") { playing?.from == TvFrom.HOME }
        assertEquals(42_000L, tv.player.lastLoad!!.positionMs)
        eventually("the phone hears goodbye") { phone.link.screen(TV_ID)!!.byeAtMs != 0L }
        eventually("home hears that it plays on") { home.last!!.playing }
    }

    @Test
    fun `leaving on the TV ends what plays, and home can play there again`() {
        letIn()
        homePlays(number = 1)

        callsAgainAfter { tv.receiver.leave() }
        val calls = home.asked.map { it.path.substringAfterLast('/') }
        assertTrue("goodbye comes before the next hello: $calls", calls.indexOf("bye") < calls.lastIndexOf("hello"))
        assertTrue("${tv.face}", tv.face is TvFace.Waiting)
        assertEquals("stop", tv.player.told.last())

        homePlays(number = 2)
    }

    @Test
    fun `a home server that starts anew and counts from one is heard`() {
        letIn()
        repeat(3) { homePlays(number = it + 1L) }

        home.startsAgain()
        eventually("the TV says hello to it") { home.isHere }
        homePlays(number = 1)
    }

    @Test
    fun `a home that does not answer stops nothing, and the TV says so and goes on trying`() {
        letIn()
        homePlays()
        home.answersNothing = true
        val before = home.asked.size
        eventually("it goes on trying") { home.asked.size > before + 3 }
        assertEquals(true, playing?.now?.playing)

        home.answersNothing = false
        tv.receiver.leave()
        eventually("it is back") { (tv.face as? TvFace.Waiting)?.home == TvAtHome.IN_TOUCH }
    }

    @Test
    fun `a token that was taken back ends it, is gone from the TV, and is not tried again`() {
        letIn()
        homePlays()

        home.token = "another-token-of-this-test"
        eventually("the TV says so") { (tv.face as? TvFace.Waiting)?.home == TvAtHome.NO_LONGER_LET_IN }

        assertEquals("stop", tv.player.told.last())
        assertNull(tv.memory.phones().single().home)
        Thread.sleep(QUIET_MS)
        val asked = home.asked.size
        Thread.sleep(QUIET_MS)
        assertEquals("nothing is asked any more", asked, home.asked.size)
    }

    @Test
    fun `forgetting the phone, or everything, ends the way home with it`() = listOf<(TvReceiver) -> Unit>(
        { it.forget("phone-1") },
        TvReceiver::forgetEverything,
    ).forEach { forget ->
        letIn()
        homePlays()

        forget(tv.receiver)

        eventually("home hears goodbye") { home.saidGoodbye }
        assertEquals(TvFace.Waiting("A test TV"), tv.face)
        assertEquals("stop", tv.player.told.last())
        assertEquals(emptyList<String>(), tv.memory.phones().map { it.id })
    }

    @Test
    fun `a visit in which only home plays counts as used, and still ends after 24 hours`() {
        letIn(StayChoice.VISIT)
        homePlays()

        repeat(4) { tv.hoursGoBy(5.0) }
        assertEquals("20 hours, all of them in use", TvFrom.HOME, playing?.from)
        tv.hoursGoBy(4.1)

        eventually("home hears goodbye") { home.saidGoodbye }
        assertEquals(TvFace.Waiting("A test TV"), tv.face)
    }

    @Test
    fun `an idle TV asks for commands and says nothing else`() {
        letIn()
        eventually("it has asked twice") { home.asked.count { it.path.endsWith("/poll") } >= 2 }

        assertEquals(0, home.asked.count { it.path.endsWith("/state") })
    }

    @Test
    fun `a TV that is too old for it is told apart before a token is made`() {
        val old = PretendOldTv()
        val answer = TvCalls("127.0.0.1", old.port).askForHome("phone-1", "a secret")
        old.close()

        assertEquals(TvAnswer.No(TvRefusal.TV_TOO_OLD), answer)
    }

    @Test
    fun `no token is made for something that only says it is the TV`() {
        tv.pair()

        val answer = calls.askForHome("phone-1", "another secret")

        assertTrue("$answer", answer is TvAnswer.Silent)
    }

    private companion object {
        const val QUIET_MS = 500L
    }
}
