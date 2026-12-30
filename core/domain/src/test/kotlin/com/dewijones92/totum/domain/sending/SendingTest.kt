package com.dewijones92.totum.domain.sending

import com.dewijones92.totum.common.ReportRedactor
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SendingTest {

    private val film = Part.Sent(Shape(codec = "hvc1", container = "mp4", height = 1080), Made.AsItIs)
    private val sound = Part.Sent(Shape(codec = "mp4a", channels = 2), Made.AsItIs)
    private val refused = Why(Reason.REFUSED, said = "701")

    private fun sending(vararg states: Pair<StepKind, StepState>) = Sending(
        itemId = "film",
        to = Receiver("TV", SendWay.DLNA),
        steps = StepKind.OF_AN_ITEM.map { kind -> Step(kind, states.toMap()[kind] ?: StepState.Waiting) },
        picture = film,
        sound = sound,
    )

    @Test
    fun `what plays is said with its picture, and whether anything was changed`() {
        val plays = sending(StepKind.PLAYING to StepState.Done(900))

        val now = plays.now() as SendNow.OnTheDevice
        assertEquals(film, now.picture)
        assertTrue(now.nothingWasChanged)
        assertTrue((plays.now(paused = true) as SendNow.OnTheDevice).paused)

        val boosted = plays.copy(sound = sound.copy(made = Made.Converted(Shape("opus"), Why(Reason.BOOST_IS_ON))))
        assertFalse("the sound was converted", (boosted.now() as SendNow.OnTheDevice).nothingWasChanged)
        val noPicture = plays.copy(picture = Part.NotThere)
        assertTrue("an episode has none to change", (noPicture.now() as SendNow.OnTheDevice).nothingWasChanged)
        val unknown = plays.copy(picture = Part.Unknown)
        assertFalse("not known is not the same as untouched", (unknown.now() as SendNow.OnTheDevice).nothingWasChanged)
    }

    @Test
    fun `a failure is said before a step that hangs, and that before one that is going on`() {
        val going = StepKind.ASKED_TO_PLAY to StepState.Going(1)
        val hangs = StepKind.FETCHES_SOUND to StepState.Hangs(2, usuallyMs = 2_000)
        val failed = StepKind.PLAYING to StepState.Failed(refused)

        assertEquals(SendNow.Doing(StepKind.ASKED_TO_PLAY), sending(going).now())
        assertEquals(SendNow.Hangs(StepKind.FETCHES_SOUND, 2, 2_000), sending(going, hangs).now())
        assertEquals(SendNow.Failed(StepKind.PLAYING, refused), sending(going, hangs, failed).now())
        assertFalse(sending(going).needsALook)
        assertTrue(sending(hangs).needsALook)
        assertTrue(sending(failed).needsALook)
        assertEquals((sending(failed).now() as SendNow.Failed).why, sending(failed).failure)
        assertEquals(null, sending(hangs).failure)
    }

    @Test
    fun `getting ready is said with how far it is, and before anything began the first step is`() {
        val ready = sending(StepKind.MADE_READY to StepState.Going(1, percent = 40))

        assertEquals(SendNow.MakingReady(film, sound, 40), ready.now())
        assertEquals(SendNow.Doing(StepKind.MADE_READY), sending().now())
        assertEquals(SendNow.Unknown, Sending(to = Receiver("TV")).now())
    }

    @Test
    fun `what was handed over while it is paused is paused, and does not wait for the device`() {
        val handedOver = sending(
            StepKind.MADE_READY to StepState.Done(1),
            StepKind.ASKED_TO_PLAY to StepState.Done(1),
            StepKind.FETCHES_PICTURE to StepState.Done(1),
            StepKind.FETCHES_SOUND to StepState.Done(1),
            StepKind.PLAYING to StepState.Waiting,
        )

        assertTrue((handedOver.now(paused = true) as SendNow.OnTheDevice).paused)
        assertEquals(SendNow.Doing(StepKind.PLAYING), handedOver.now(paused = false))
    }

    @Test
    fun `it reads what it wrote`() {
        val all = sending(
            StepKind.MADE_READY to StepState.NotNeeded,
            StepKind.ASKED_TO_PLAY to StepState.Failed(refused, 3_000),
            StepKind.FETCHES_PICTURE to StepState.CannotSee(Unseen.FETCHED_ELSEWHERE),
            StepKind.FETCHES_SOUND to StepState.Hangs(5, 6),
            StepKind.PLAYING to StepState.Going(7, 8),
        ).copy(
            to = Receiver("TV", SendWay.TOTUM_TV, "A model", Plays.SaidByIt(listOf(Shape("avc1")))),
            picture = film.copy(made = Made.Repackaged("mkv", "mp4"), heightNow = 720),
            sound = Part.LeftOut(Why(Reason.CANNOT_BE_READ)),
            from = ComesFrom.PI,
            fetched = Fetched(9, 10),
            tried = listOf(Tried(film, sound, refused, 11)),
            without = listOf(Without(Extra.BOOST, Why(Reason.THE_ORIGINAL_IS_SENT))),
            playedAfterMs = 12,
            saidAtMs = 13,
        )

        assertEquals(all, SendingText.read(SendingText.write(all)))
    }

    @Test
    fun `what a newer Totum says is read as far as it is known`() {
        val newer = """
            {"itemId":"film","to":{"name":"TV","way":"HOLOGRAM","colour":"red"},"mood":"good","from":"THE_MOON",
             "picture":{"type":"sent","what":{"codec":"avc1","depth":3},"made":{"type":"still-video","seconds":10}},
             "sound":{"type":"whispered","volume":1},
             "steps":[{"kind":"CONNECTED","state":{"type":"done","tookMs":5}},
                      {"kind":"BEAMED","state":{"type":"half-done","half":1}}],
             "without":[{"extra":"SMELL","why":{"reason":"NO_NOSE","said":"no"}}]}
        """.trimIndent()

        val read = SendingText.read(newer)

        assertEquals(Receiver("TV", SendWay.UNKNOWN), read?.to)
        assertEquals(ComesFrom.UNKNOWN, read?.from)
        assertEquals(Part.Sent(Shape("avc1"), Made.Unknown), read?.picture)
        assertEquals(Part.Unknown, read?.sound)
        assertEquals(
            listOf(Step(StepKind.CONNECTED, StepState.Done(5)), Step(StepKind.UNKNOWN, StepState.Unknown)),
            read?.steps,
        )
        assertEquals(listOf(Without(Extra.UNKNOWN, Why(Reason.UNKNOWN, "no"))), read?.without)
    }

    @Test
    fun `a report says which captions were sent, how, and whether the device took them`() {
        val beside = sending().copy(captions = Captions("cy", beside = true, fetched = true))
        val inThePieces = sending().copy(captions = Captions("en"))
        val none = sending().copy(without = listOf(Without(Extra.CAPTIONS, Why(Reason.THIS_WAY_CANNOT_CARRY_IT))))

        assertTrue(beside.inOneLine(), "captions cy beside it, fetched" in beside.inOneLine())
        assertTrue(inThePieces.inOneLine(), "captions en in its pieces, not fetched" in inThePieces.inOneLine())
        assertTrue(none.inOneLine(), "without: CAPTIONS (THIS_WAY_CANNOT_CARRY_IT)" in none.inOneLine())
        assertEquals(beside, SendingText.read(SendingText.write(beside)))
    }

    @Test
    fun `an older Totum says less, and what is no message is nothing`() {
        assertEquals(Sending(to = Receiver("TV")), SendingText.read("""{"to":{"name":"TV"}}"""))
        assertNull(SendingText.read("""{"steps":[]}"""))
        assertNull(SendingText.read("not a message"))
    }

    @Test
    fun `an address or a key in what the device answered is in no text, wherever the answer stands`() {
        val answer = "404 for http://192.168.1.20:8099/s/k3yInThePath/film.mp4?token=k3yInAQuery (Bearer k3yInTheHead)"
        val why = Why(Reason.DID_NOT_FETCH_IT, answer)
        val everywhere = sending(StepKind.PLAYING to StepState.Failed(why)).copy(
            picture = film.copy(made = Made.Converted(Shape("av01"), why)),
            sound = Part.LeftOut(why),
            tried = listOf(Tried(Part.LeftOut(why), sound, why)),
            without = listOf(Without(Extra.BOOST, why)),
        )
        val fromAnotherTotum = SendingText.read(
            """{"to":{"name":"TV"},"without":[{"why":{"said":"$answer"}}]}""",
        )

        listOf(
            everywhere.inOneLine(),
            everywhere.toString(),
            SendingText.write(everywhere),
            fromAnotherTotum.toString(),
        ).forEach { text ->
            assertTrue(text, "404 for http" in text)
            listOf("192.168", "k3y", "film.mp4").forEach { assertFalse("$it is in: $text", it in text) }
        }
    }

    @Test
    fun `the id of a phone's file is there without the path that is written in it`() {
        val key = PhoneMediaIds.keyOf("42", "/made/up/Tin boat.m4a")
        val whole = PhoneMediaIds.id(PhoneMediaKind.AUDIO, key).value
        assertEquals("/made/up/Tin boat.m4a", PhoneMediaIds.pathOf(key))

        val line = sending().copy(itemId = whole).inOneLine()

        assertTrue(line, line.startsWith("${PhoneMediaIds.id(PhoneMediaKind.AUDIO, "42").value} to "))
        assertFalse(line, key.substringAfter("42.") in line)
        assertEquals(PhoneMediaIds.withoutPath(whole), ReportRedactor(keepIdentifiers = true).redact(whole))
    }

    @Test
    fun `the line for the log names the step that hangs, what was done and what was tried`() {
        val line = sending(StepKind.FETCHES_SOUND to StepState.Hangs(1, 2_000)).copy(
            picture = film.copy(made = Made.Converted(Shape("av01"), Why(Reason.CANNOT_PLAY_THIS_FORMAT))),
            tried = listOf(Tried(film, sound, refused, 3_000)),
        ).inOneLine()

        listOf(
            "film to \"TV\" over DLNA [model=?]",
            "FETCHES_SOUND HANGS (usually 2000ms)",
            "hvc1/mp4/1080p converted from av01 (CANNOT_PLAY_THIS_FORMAT)",
            "dropped after 3000ms (REFUSED: 701)",
        ).forEach { part -> assertTrue("$part is not in: $line", part in line) }
    }

    @Test
    fun `a whole page as an answer is cut, with a sign that it was, and reads back as the same`() {
        val said = Said.by("Not found. ".repeat(500))

        assertEquals(Said.MOST, said.words.length)
        assertTrue(said.words, said.words.endsWith("…"))
        assertEquals(said, Said.by(said.words))
        val short = "701 Transition not available"
        assertEquals(short, Said.by(short).words)
    }

    @Test
    fun `an answer is cleaned before it is cut, so a key on the edge is not left there in half`() {
        val said = Said.by("x ".repeat(92) + "Bearer k3yInTheHead0123456789")

        assertFalse(said.words, "k3y" in said.words)
    }

    @Test
    fun `an emoji on the edge is kept whole or not at all`() {
        val words = Said.by("😀".repeat(150)).words

        assertEquals("😀".repeat(99) + "…", words)
    }
}
