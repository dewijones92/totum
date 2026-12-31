package com.dewijones92.totum.cast

import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.di.fake.FakeSignedInDevices
import com.dewijones92.totum.operations.Ended
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.FakeMemory
import com.dewijones92.totum.playback.cast.tv.FakeTvPlayer
import com.dewijones92.totum.playback.cast.tv.PairedTvsInMemory
import com.dewijones92.totum.playback.cast.tv.StayChoice
import com.dewijones92.totum.playback.cast.tv.TV_ID
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvFacts
import com.dewijones92.totum.playback.cast.tv.TvNote
import com.dewijones92.totum.playback.cast.tv.TvReceiver
import com.dewijones92.totum.playback.cast.tv.TvStay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone's half of letting a TV in, against the real Totum TV. */
@OptIn(ExperimentalCoroutinesApi::class)
class TvFromHomeTest {
    private val memory = FakeMemory()
    private val receiver = TvReceiver(
        memory = memory,
        facts = { TvFacts(TV_ID, "A test TV", "AVC:1080", 1080) },
        player = FakeTvPlayer(),
        newPin = { PIN },
        onFace = {},
    )
    private val port = receiver.start(0)
    private val tvs = PairedTvsInMemory("phone-1", "A phone")
    private val server = FakeSignedInDevices()
    private var address: String? = "http://localhost:1"
    private var timesLetIn = 0
    private val ends = mutableListOf<Ended>()
    private val tv = DiscoveredDevice(
        id = "totum-tv-$TV_ID",
        name = "A test TV",
        host = "127.0.0.1",
        port = port,
        protocol = DiscoveredProtocol.TOTUM_TV,
        deviceId = TV_ID,
    )

    @After
    fun stop() = receiver.stop()

    private fun pair(choice: StayChoice?) {
        val calls = TvCalls("127.0.0.1", port, TV_ID)
        val asked = (calls.startPairing(tvs.phoneId, tvs.phoneName) as TvAnswer.Yes).value
        tvs.keep(TV_ID, (calls.finishPairing(asked, tvs.phoneId, PIN, choice) as TvAnswer.Yes).value, choice)
    }

    private fun TestScope.fromHome(home: HomeForTvs = HomeForTvs { address }): TvFromHome {
        val operations = Operations()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { operations.ended.collect { ends += it } }
        return TvFromHome(
            tvs = tvs,
            server = server,
            home = home,
            operations = operations,
            scope = this,
            signedOutLater = { LATER },
            onLetIn = { timesLetIn++ },
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
    }

    private fun TestScope.saidYes(fromHome: TvFromHome) {
        fromHome.ask(tv, "a test")
        fromHome.answer(yes = true)
        advanceUntilIdle()
    }

    private fun TestScope.homeAnswers(fromHome: TvFromHome) {
        val telling = launch { fromHome.tellWhatIsOwed(flowOf(true)) }
        runCurrent()
        telling.cancel()
        runCurrent()
    }

    private val timesToldAt = mutableListOf<Long>()

    /** A TV is let in, and the home server goes on answering or not, as [answers] says. */
    private fun TestScope.letInWhile(answers: Flow<Boolean>) {
        pair(StayChoice.MINE)
        val fromHome = fromHome()
        saidYes(fromHome)
        server.beforeAnswering = { timesToldAt += testScheduler.currentTime }
        backgroundScope.launch { fromHome.tellWhatIsOwed(answers) }
        runCurrent()
    }

    private val failure: String get() = (ends.last().end as OperationEnd.Failed).why

    private fun keyOnTheTv() = memory.phones().single().home

    @Test
    fun `a visited TV is let in as a visit, says when that ends, and holds the key`() = runTest {
        pair(StayChoice.VISIT)
        val fromHome = fromHome()

        fromHome.ask(tv, "a test")
        val question = fromHome.question.value
        assertEquals(LetTvInQuestion(tv, (tvs.stayOf(TV_ID) as TvStay.Visit).untilMs), question)
        assertEquals("nothing is made before the answer", emptyList<String>(), server.asked)
        fromHome.answer(yes = true)
        advanceUntilIdle()

        assertNull(fromHome.question.value)
        assertEquals(listOf("let in $TV_ID as a visit"), server.asked)
        assertNotNull(keyOnTheTv())
        assertEquals(1, timesLetIn)
        assertTrue("${ends.last()}", ends.last().end is OperationEnd.Done)
        assertEquals(emptySet<String>(), tvs.notes.owed())
    }

    @Test
    fun `one's own TV is let in as that, with no end to name`() = runTest {
        pair(StayChoice.MINE)
        val fromHome = fromHome()

        fromHome.ask(tv, "a test")
        assertNull(fromHome.question.value!!.endsAtMs)
        fromHome.answer(yes = true)
        advanceUntilIdle()

        assertEquals(listOf("let in $TV_ID as mine"), server.asked)
    }

    @Test
    fun `not now changes nothing`() = runTest {
        pair(StayChoice.VISIT)
        val fromHome = fromHome()

        fromHome.ask(tv, "a test")
        fromHome.answer(yes = false)
        advanceUntilIdle()

        assertNull(fromHome.question.value)
        assertEquals(emptyList<String>(), server.asked)
        assertNull(keyOnTheTv())
        assertTrue("the button in the row stays", fromHome.canLetIn(tv))
    }

    @Test
    fun `it is not offered under the kid lock, signed out, for a stranger or for a TV that is not found`() = runTest {
        var kidLocked = false
        var token = "a-token"
        var homeAnswers = true
        var homeServerBase = "home.example"
        val fromHome = fromHome { homeAddressForTvs(kidLocked, token, homeAnswers, homeServerBase) }

        assertFalse("not paired", fromHome.canLetIn(tv))
        pair(null)
        tvs.answer(TV_ID, StayChoice.VISIT)
        assertFalse("the TV has not heard that it is visited", fromHome.canLetIn(tv))
        pair(StayChoice.VISIT)
        assertTrue("unlocked and signed in", fromHome.canLetIn(tv))
        assertFalse("only remembered", fromHome.canLetIn(tv.copy(remembered = true)))
        assertFalse("not a Totum TV", fromHome.canLetIn(tv.copy(protocol = DiscoveredProtocol.DLNA)))

        kidLocked = true
        assertFalse("under the kid lock", fromHome.canLetIn(tv))
        fromHome.ask(tv, "a test")
        assertNull(fromHome.question.value)

        kidLocked = false
        token = ""
        assertFalse("signed out", fromHome.canLetIn(tv))
        fromHome.ask(tv, "a test")
        assertNull(fromHome.question.value)

        token = "a-token"
        homeAnswers = false
        assertFalse("home silent", fromHome.canLetIn(tv))

        homeAnswers = true
        homeServerBase = ""
        assertFalse("no home address", fromHome.canLetIn(tv))
    }

    @Test
    fun `no token is made for a TV that does not answer`() = runTest {
        pair(StayChoice.VISIT)
        receiver.stop()

        saidYes(fromHome())

        assertEquals(emptyList<String>(), server.asked)
        assertTrue(failure, "It does not answer" in failure)
    }

    @Test
    fun `a home server that says no is quoted, and nothing is signed out for it`() = runTest {
        pair(StayChoice.VISIT)
        server.refusing["let in"] = HomeAnswer.No(HomePiCall.NEEDS_UPDATING, piTooOld = true)

        saidYes(fromHome())

        assertTrue(failure, HomePiCall.NEEDS_UPDATING in failure)
        assertEquals(listOf("let in $TV_ID as a visit"), server.asked)
        assertNull(keyOnTheTv())
    }

    @Test
    fun `a sign-out is owed from before the token is made until the TV holds it`() = runTest {
        pair(StayChoice.MINE)
        var owed = emptySet<String>()
        server.beforeAnswering = { owed = tvs.notes.owed() }

        saidYes(fromHome())

        assertEquals("this app can be closed at any moment", setOf(TV_ID), owed)
        assertEquals(TvNote.LET_IN, tvs.notes.standingOf(TV_ID))
    }

    @Test
    fun `an answer that is no clear no can come after the token was made, so that is ended`() = runTest {
        pair(StayChoice.VISIT)
        val fromHome = fromHome()
        listOf(HomeAnswer.No(HomePiCall.MADE_NO_SENSE), HomeAnswer.No("❌ HTTP 502", 502), OFF).forEach { unclear ->
            server.refusing["let in"] = unclear
            server.asked.clear()

            saidYes(fromHome)

            assertEquals(unclear.reason, listOf("let in $TV_ID as a visit", TV_ID), server.asked)
            assertEquals(emptySet<String>(), tvs.notes.owed())
        }
    }

    @Test
    fun `a clear no leaves everything as it was`() = runTest {
        pair(StayChoice.MINE)
        val fromHome = fromHome()
        server.refusing["let in"] = HomeAnswer.No("❌ HTTP 429", 429)
        saidYes(fromHome)
        assertNull(tvs.notes.standingOf(TV_ID))

        tvs.notes.owe(TV_ID)
        saidYes(fromHome)
        assertEquals("what was owed is owed still", TvNote.OWED, tvs.notes.standingOf(TV_ID))

        tvs.notes.wasLetIn(TV_ID)
        saidYes(fromHome)
        assertEquals("what was let in is in still", TvNote.LET_IN, tvs.notes.standingOf(TV_ID))
        assertEquals(List(3) { "let in $TV_ID as mine" }, server.asked)
    }

    @Test
    fun `a token that could not be handed over is ended again`() = runTest {
        pair(StayChoice.VISIT)
        server.beforeAnswering = { receiver.stop() }

        saidYes(fromHome())

        assertEquals(listOf("let in $TV_ID as a visit", TV_ID), server.asked)
        assertEquals(emptySet<String>(), tvs.notes.owed())
        assertFalse(failure, LATER in failure)
        assertEquals(0, timesLetIn)
    }

    @Test
    fun `a sign-out that cannot be told is said, noted, and told when the home server answers again`() = runTest {
        pair(StayChoice.VISIT)
        server.beforeAnswering = { receiver.stop() }
        server.refusing[TV_ID] = OFF
        val fromHome = fromHome()

        saidYes(fromHome)
        assertTrue(failure, LATER in failure)
        assertEquals(setOf(TV_ID), tvs.notes.owed())
        homeAnswers(fromHome)
        assertEquals("it still did not hear it", setOf(TV_ID), tvs.notes.owed())
        server.refusing.clear()
        homeAnswers(fromHome)

        assertEquals(emptySet<String>(), tvs.notes.owed())
        assertEquals(TV_ID, server.asked.last())
        val before = server.asked.size
        homeAnswers(fromHome)
        assertEquals("it is told once", before, server.asked.size)
    }

    @Test
    fun `forgetting a TV that was let in ends that at home too`() = runTest {
        pair(StayChoice.MINE)
        val fromHome = fromHome()
        saidYes(fromHome)

        tvs.forget(TV_ID)
        homeAnswers(fromHome)

        assertEquals(listOf("let in $TV_ID as mine", TV_ID), server.asked)
        assertEquals(emptySet<String>(), tvs.notes.owed())
    }

    @Test
    fun `a TV forgotten while the home server answers all along is signed out at once, and once`() = runTest {
        letInWhile(answers = MutableStateFlow(true))
        assertEquals(emptyList<Long>(), timesToldAt)

        tvs.forget(TV_ID)
        runCurrent()

        assertEquals(TV_ID, server.asked.last())
        assertEquals(emptySet<String>(), tvs.notes.owed())
        advanceTimeBy(A_DAY_MS)
        assertEquals(1, timesToldAt.size)
    }

    @Test
    fun `a sign-out that fails is tried again after pauses that grow, until it is told`() = runTest {
        letInWhile(answers = MutableStateFlow(true))
        server.refusing[TV_ID] = HomeAnswer.No("❌ HTTP 502")

        tvs.forget(TV_ID)
        advanceTimeBy(A_DAY_MS)

        val pauses = timesToldAt.zipWithNext { before, next -> (next - before) / A_MINUTE_MS.toDouble() }
        assertEquals(listOf(0.5, 1.0, 2.0, 4.0, 8.0, 16.0, 32.0, 60.0, 60.0), pauses.take(9))
        assertEquals("never more often than once an hour", 60.0, pauses.drop(7).min(), 0.0)
        assertEquals(setOf(TV_ID), tvs.notes.owed())

        server.refusing.clear()
        advanceTimeBy(A_DAY_MS)
        assertEquals(emptySet<String>(), tvs.notes.owed())
        val told = timesToldAt.size
        advanceTimeBy(A_DAY_MS)
        assertEquals("then there is rest", told, timesToldAt.size)
    }

    @Test
    fun `nothing is tried while the home server does not answer, and at once when it does`() = runTest {
        val answers = MutableStateFlow(false)
        letInWhile(answers)

        tvs.forget(TV_ID)
        advanceTimeBy(A_DAY_MS)
        assertEquals(emptyList<Long>(), timesToldAt)

        answers.value = true
        runCurrent()
        assertEquals(1, timesToldAt.size)
        assertEquals(emptySet<String>(), tvs.notes.owed())
    }

    @Test
    fun `a TV that is let in again is not signed out for what was owed before`() = runTest {
        pair(StayChoice.MINE)
        val fromHome = fromHome()
        assertEquals(LATER, fromHome.signOutLater(TV_ID))
        saidYes(fromHome)

        homeAnswers(fromHome)

        assertEquals(listOf("let in $TV_ID as mine"), server.asked)
    }

    private companion object {
        const val PIN = "246810"
        const val A_MINUTE_MS = 60_000L
        const val A_DAY_MS = 24 * 60 * A_MINUTE_MS
        const val LATER = "it is told later"
        val OFF = HomeAnswer.No(HomePiCall.DID_NOT_ANSWER, unreachable = true)
    }
}
