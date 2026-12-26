package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.failure
import com.dewijones92.totum.domain.sending.isPlaying
import com.dewijones92.totum.playback.cast.SendingRecorder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class DeckSendingTest {

    @Volatile
    private var now = 1_000_000L
    private val recording = RecordingPlayer()
    private var onPlay: (SendingRecorder) -> Unit = {}
    private var onStepDown: (SendingRecorder) -> String? = { null }

    private val player = object : TargetPlayer by recording, TellsWhatItSends {
        private var recorder: SendingRecorder? = null

        override fun tellsWhatItSendsTo(recorder: SendingRecorder) {
            this.recorder = recorder
        }

        override fun play(request: PlayRequest) {
            recording.positionMs = 0
            recording.play(request)
            recorder?.let(onPlay)
        }

        override fun stepPictureDown(fromMs: Long?): String? = recorder?.let(onStepDown)
    }

    private fun deck(kind: TargetKind) = TargetDeck(
        Target("there", "A test target", kind),
        player,
        object : TargetLink {
            override suspend fun connect(): String {
                now += 200
                return "sink"
            }
            override suspend fun release() = Unit
        },
        TargetSounds { item, _ -> "https://sound/${item.item.id.value}" },
        Files.createTempDirectory("deck-sending").toFile().resolve("target.json"),
        clock = { now },
    )

    private suspend fun started(kind: TargetKind = TargetKind.SPEAKER): TargetDeck = deck(kind).also {
        it.accept(
            TargetQueueRequest(listOf(youtubeItem("aaaaaaaaaaa")), QueueMode.REPLACE, from = Requester("a", "A phone")),
        )
        it.startPending()
    }

    /** As a phone gets it, over the wire. */
    private suspend fun TargetDeck.toldToAPhone(): Sending? =
        TargetsJson.encodeToString(TargetState.serializer(), state())
            .let { TargetsJson.decodeFromString(TargetState.serializer(), it) }
            .sending

    private fun Sending.stateOf(kind: StepKind) = steps.first { it.kind == kind }.state

    @Test
    fun `a speaker that was asked to play has it, and plays once its place moves`() = runBlocking {
        val deck = started()

        val waiting = checkNotNull(deck.toldToAPhone())
        assertEquals("aaaaaaaaaaa", waiting.itemId)
        assertEquals(SendWay.SPEAKER, waiting.to.way)
        assertEquals("A test target", waiting.to.name)
        assertEquals(StepState.Done(200), waiting.stateOf(StepKind.CONNECTED))
        assertEquals(StepState.NotNeeded, waiting.stateOf(StepKind.MADE_READY))
        assertTrue(waiting.stateOf(StepKind.PLAYING) is StepState.Going)

        now += 600
        recording.positionMs = 250
        deck.state()
        assertTrue(checkNotNull(deck.toldToAPhone()).isPlaying)
    }

    @Test
    fun `a video on a speaker is told as sound only, because the speaker has no picture`() = runBlocking {
        val told = checkNotNull(started().toldToAPhone())

        assertEquals(Reason.PLAYS_SOUND_ONLY, (told.picture as Part.LeftOut).why.reason)
        assertEquals(ComesFrom.PI, told.from)
    }

    @Test
    fun `what the player tells of its own is what a phone sees, under the id a phone knows`() = runBlocking {
        onPlay = { recorder ->
            recorder.begin("there|aaaaaaaaaaa")
            recorder.about("there|aaaaaaaaaaa") { copy(picture = Part.Sent(Shape("AVC", height = 720), Made.AsItIs)) }
        }

        val told = checkNotNull(started(TargetKind.TV).toldToAPhone())

        assertEquals("aaaaaaaaaaa", told.itemId)
        assertEquals(720, (told.picture as Part.Sent).what.height)
        assertTrue(told.stateOf(StepKind.ASKED_TO_PLAY) is StepState.Done)
        assertEquals("nothing is ticked that nobody saw", StepState.Waiting, told.stateOf(StepKind.MADE_READY))
    }

    @Test
    fun `a picture sent smaller is asked for once more, and plays only once its place moves again`() = runBlocking {
        val name = "there|aaaaaaaaaaa"
        onPlay = { it.begin(name) }
        onStepDown = { recorder ->
            recorder.tryAnotherWay(name, Why(Reason.TOO_SLOW))
            "📉 It is sent smaller now"
        }
        val deck = started(TargetKind.TV)
        now += 600
        recording.positionMs = 1_000
        deck.watch()
        assertTrue(checkNotNull(deck.toldToAPhone()).isPlaying)

        now += 10_000
        deck.watch()
        val again = checkNotNull(deck.toldToAPhone())
        assertEquals(Reason.TOO_SLOW, again.tried.single().why.reason)
        assertTrue(again.stateOf(StepKind.ASKED_TO_PLAY) is StepState.Done)
        assertTrue(again.stateOf(StepKind.PLAYING) is StepState.Going)

        now += 600
        recording.positionMs = 1_500
        deck.state()
        assertTrue(checkNotNull(deck.toldToAPhone()).isPlaying)
    }

    @Test
    fun `an item that fails there is told with its reason, and nothing is told once nothing is on`() = runBlocking {
        val sending = DeckSending("A test target", TargetKind.SPEAKER) { now }
        assertNull(sending.now())

        val item = checkNotNull(youtubeItem("aaaaaaaaaaa").toPlayable())
        val request = PlayRequest("https://example.com/a", "sink", SoundSettings(), 0, false, "A")
        sending.sends(item, request, recording::play)
        sending.plays()
        sending.failed("exit 2")

        assertEquals(Why(Reason.STOPPED_WITH_AN_ERROR, "exit 2"), sending.now()?.failure)
        sending.end()
        assertNull(sending.text(at = "aaaaaaaaaaa"))
        assertFalse(sending.now()?.isPlaying == true)
    }

    @Test
    fun `a refused original with no other way ends as a failure on the Pi too`() = runBlocking {
        val name = "there|aaaaaaaaaaa"
        onPlay = { recorder ->
            recorder.begin(name)
            recorder.tryAnotherWay(name, Why(Reason.REFUSED))
        }

        val after = checkNotNull(waitingAtAFailure(TargetKind.TV).toldToAPhone())
        assertEquals(Reason.STOPPED_WITH_AN_ERROR, after.failure?.reason)
        assertEquals(Reason.REFUSED, after.tried.single().why.reason)
        assertFalse(after.steps.any { it.state is StepState.Going })
    }

    @Test
    fun `a failure stays on the card while the deck waits at it, until something new is asked`() = runBlocking {
        val triesAgain = waitingAtAFailure()
        triesAgain.control(TargetControl(TargetAction.PLAY))
        assertNull("a new try has no failure yet", checkNotNull(triesAgain.toldToAPhone()).failure)

        val movesOn = waitingAtAFailure()
        movesOn.control(TargetControl(TargetAction.NEXT))
        val next = checkNotNull(movesOn.toldToAPhone())
        assertEquals("bbbbbbbbbbb", next.itemId)
        assertNull(next.failure)

        val stops = waitingAtAFailure()
        stops.control(TargetControl(TargetAction.STOP))
        assertNull("nothing is on, so nothing is told", stops.toldToAPhone())
    }

    /** A deck of its own that waits at the first of two items, with the failure on the card. */
    private suspend fun waitingAtAFailure(kind: TargetKind = TargetKind.SPEAKER): TargetDeck {
        recording.failure = null
        val deck = deck(kind)
        val items = listOf(youtubeItem("aaaaaaaaaaa"), youtubeItem("bbbbbbbbbbb"))
        deck.accept(TargetQueueRequest(items, QueueMode.REPLACE, from = Requester("a", "A phone")))
        deck.startPending()
        val before = checkNotNull(deck.toldToAPhone())
        assertNull(before.failure)
        assertTrue(before.stateOf(StepKind.PLAYING) is StepState.Going)
        recording.failure = "it cannot play this"

        deck.ended(failed = true)

        val waiting = checkNotNull(deck.toldToAPhone())
        assertEquals("aaaaaaaaaaa", waiting.itemId)
        assertEquals(Why(Reason.STOPPED_WITH_AN_ERROR, "it cannot play this"), waiting.failure)
        return deck
    }
}
