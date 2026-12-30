package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.cli.serve.targets.podcastItem
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.playback.cast.tv.FakeMemory
import com.dewijones92.totum.playback.cast.tv.FakeTvPlayer
import com.dewijones92.totum.playback.cast.tv.HomeKey
import com.dewijones92.totum.playback.cast.tv.PretendPhone
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvAtHome
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFacts
import com.dewijones92.totum.playback.cast.tv.TvFrom
import com.dewijones92.totum.playback.cast.tv.TvKey
import com.dewijones92.totum.playback.cast.tv.TvLoad
import com.dewijones92.totum.playback.cast.tv.TvReceiver
import com.dewijones92.totum.playback.cast.tv.TvTimings
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Totum TV itself without its screen, let in by a phone that is then gone, and all between it and the sound. */
internal class ATvPlaysOnWithItsPhoneGoneTest : WithTheRealGate() {
    private val memory = FakeMemory()
    private val player = FakeTvPlayer()

    @Volatile private var face: TvFace? = null
    private val receiver = TvReceiver(
        memory = memory,
        facts = { TvFacts(TV, "Attic", "AVC:1080", 1080) },
        player = player,
        homeTimings = TvTimings(
            reportMs = 100,
            retryMs = 100,
            lostAfterMs = Long.MAX_VALUE,
            longestRetryMs = 400,
            reportsWhenIdle = false,
        ),
        newPin = { PIN },
        onFace = { face = it },
    )
    private val hand = PretendPhone("phone-1", "A phone", { TV })

    @After
    fun leave() {
        receiver.stop()
        hand.gone()
    }

    private fun thePhoneLetsItInAndIsGone() {
        val calls = TvCalls("127.0.0.1", receiver.start(0))
        val asked = (calls.startPairing(hand.id, hand.name) as TvAnswer.Yes).value
        val secret = (calls.finishPairing(asked, hand.id, PIN) as TvAnswer.Yes).value
        val proved = (calls.askForHome(hand.id, secret) as TvAnswer.Yes).value
        val key = HomeKey.of("http://localhost:${gate.port}", letIn(TV))!!
        assertEquals(TvAnswer.Yes(Unit), calls.giveHome(proved, key))
        hand.gone()
        waitUntil("the TV is a target") { tvs.isHere(TV) && tvs.known().any { it.id == TV } }
    }

    private suspend fun play(vararg items: String) {
        deck().accept(TargetQueueRequest(items.map(::podcastItem), QueueMode.REPLACE))
        decks.startInBackground(deck())
    }

    private fun given(title: String): TvLoad {
        waitUntil("\"$title\" reaches the TV") { player.lastLoad?.title == title }
        return player.lastLoad!!
    }

    private fun fetch(load: TvLoad, token: String?) =
        call(load.url.removePrefix("http://localhost:${gate.port}"), token).status

    @Test
    fun `sound goes on, the next in the queue comes, and the remote works, with no phone there`(): Unit = runBlocking {
        thePhoneLetsItInAndIsGone()
        play("one", "two")

        val first = given("Blonk one")
        assertEquals(200, fetch(first, first.home!!.token))
        assertEquals("the address alone opens nothing", 401, fetch(first, null))
        player.becomes(player.state.copy(positionMs = 1_000))
        eventually("the first plays") { it.playing && !it.starting && it.at == 0 }
        assertEquals(TvFrom.HOME, (face as TvFace.Playing).from)

        player.becomes(player.state.copy(positionMs = 3_000, playing = false, ended = true))
        val second = given("Blonk two")
        assertEquals(200, fetch(second, second.home!!.token))
        eventually("the second plays") { it.playing && !it.starting && it.at == 1 }

        receiver.press(TvKey.PLAY_PAUSE)
        eventually("the remote pauses it") { !it.playing }
        waitUntil("the TV is told") { !player.state.playing }
        deck().control(TargetControl(TargetAction.PLAY))
        waitUntil("a phone far away plays it on") { player.state.playing }
    }

    @Test
    fun `once it is signed out it stops, forgets its token, and is refused`(): Unit = runBlocking {
        thePhoneLetsItInAndIsGone()
        play("one")
        val load = given("Blonk one")
        val token = load.home!!.token
        assertEquals(200, fetch(load, token))

        assertEquals(204, call("/auth/revoke?id=$TV", phone, "x=1").status)

        waitUntil("the TV says so") { (face as? TvFace.Waiting)?.home == TvAtHome.NO_LONGER_LET_IN }
        assertEquals("stop", player.told.last())
        assertNull(memory.phones().single().home)
        assertEquals(401, fetch(load, token))
        assertEquals(401, call("/fetch/tv/$TV/screen/hello", token, "x=1").status)
        waitUntil("it is no target any more") { tvs.known().isEmpty() }
        assertTrue(decks.all().isEmpty())
    }

    @Test
    fun `leaving on the TV pauses the queue at home, and it can be played on from there`(): Unit = runBlocking {
        thePhoneLetsItInAndIsGone()
        play("one", "two")
        given("Blonk one")
        player.becomes(player.state.copy(positionMs = 1_000))
        eventually("it plays") { it.playing && !it.starting }

        receiver.leave()
        eventually("home knows") { !it.playing }
        assertTrue("$face", face is TvFace.Waiting)
        waitUntil("it is there again") { tvs.isHere(TV) }

        val loads = player.told.count { it.startsWith("load") }
        deck().control(TargetControl(TargetAction.PLAY))
        waitUntil("it plays there again") {
            player.told.count { it.startsWith("load") } > loads && player.state.playing
        }
        assertEquals("one", deck().state().current?.item?.itemId)
    }

    private companion object {
        const val PIN = "246810"
    }
}
