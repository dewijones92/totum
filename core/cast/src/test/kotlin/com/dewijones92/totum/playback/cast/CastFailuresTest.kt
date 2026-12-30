package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.SendingText
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.inOneLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

class CastFailuresTest {

    private var clock = 1_000_000L
    private val tv = FakeCastTv()

    private fun failures() = CastFailures(tv, { clock })

    private val card: Sending get() = tv.told.single()

    private val failedSteps: List<StepKind> get() = card.steps.filter { it.state is StepState.Failed }.map { it.kind }

    private fun plays(mediaId: String) = tv.sendings(mediaId).run {
        begin(mediaId)
        listOf(StepKind.MADE_READY, StepKind.FETCHES_SOUND, StepKind.PLAYING).forEach { done(it, mediaId) }
    }

    @Test
    fun `one or two failures say nothing to the user, the third does`() {
        val f = failures()

        assertFalse(f.failed("a", "manifest.mpd", IOException("boom")))
        assertFalse(f.failed("a", "manifest.mpd", IOException("boom")))
        assertTrue(f.failed("a", "manifest.mpd", IOException("boom")))

        assertEquals(listOf<Pair<String, String?>>("a" to "it could not be read"), tv.failures)
    }

    @Test
    fun `it is told once, however many more failures follow`() {
        val f = failures()

        repeat(6) { f.failed("a", "audio/0.m4s", IOException("boom")) }

        assertEquals(1, tv.failures.size)
    }

    @Test
    fun `failures that are a minute apart are not a pattern`() {
        val f = failures()

        repeat(5) {
            f.failed("a", "manifest.mpd", IOException("boom"))
            clock += 61_000
        }

        assertTrue(tv.failures.isEmpty())
    }

    @Test
    fun `a file with no readable tracks is told as its track list being at the end`() {
        val f = failures()

        repeat(3) { f.failed("a", "manifest.mpd", NoReadableTracks("a", "0 track(s): none; seekability unknown")) }

        assertEquals(CastFailures.trackListAtTheEnd, tv.failures.single().second)
    }

    @Test
    fun `the reason is found under a wrapping exception too`() {
        val wrapped = IOException("could not prepare", NoReadableTracks("a", "0 track(s)"))

        assertEquals(CastFailures.trackListAtTheEnd, CastFailures.reasonOf(wrapped))
    }

    @Test
    fun `a person reads that the file is gone, and never what the system said with its path`() {
        val said = FileNotFoundException("/made/up/Tin boat.m4a: open failed: ENOENT")
        mapOf(
            SourceGone(said) to Reason.FILE_IS_GONE,
            IOException("could not prepare", said) to Reason.CANNOT_BE_READ,
        ).forEach { (cause, reason) ->
            tv.failures.clear()
            val f = failures()
            plays("a")

            repeat(3) { f.failed("a", "manifest.mpd", cause) }

            assertEquals(Why(reason), (card.steps.first { it.state is StepState.Failed }.state as StepState.Failed).why)
            assertFalse(tv.failures.toString(), "/made/up" in tv.failures.single().second.orEmpty())
            val copied = SendingText.write(card) + card.inOneLine()
            assertTrue(copied, reason.name in copied)
            assertFalse("a report or a copy of the details holds the path: $copied", "/made/up" in copied)
        }
    }

    @Test
    fun `what the source answered is told, because Totum says that itself`() {
        assertEquals("the source answered 403", CastFailures.reasonOf(SourceSaidNo(403)))
        assertEquals(Why(Reason.CANNOT_BE_READ, "the source answered 403"), CastFailures.whyOf(SourceSaidNo(403)))
    }

    @Test
    fun `a file that is gone is told at the first miss, and once`() {
        val f = failures()
        val gone = SourceGone(IOException("boom"))

        assertTrue(f.failed("a", "manifest.mpd", gone))
        repeat(3) { assertFalse(f.failed("a", "manifest.mpd", gone)) }

        assertEquals(listOf<Pair<String, String?>>("a" to "the file is no longer there"), tv.failures)
    }

    @Test
    fun `a file counts as gone only when it is a file and is not there`() {
        val cause = IOException("boom")
        val there = File.createTempFile("made-up", ".m4a").apply { deleteOnExit() }

        assertSame(cause, SourceGone.orSame(there.path, cause))
        listOf("https://songs.example/tin-boat.m4a", "content://media/external/audio/media/42").forEach {
            assertSame(it, cause, SourceGone.orSame(it, cause))
        }
        assertTrue(there.delete())
        assertTrue(SourceGone.orSame(there.path, cause) is SourceGone)
        assertTrue(SourceGone.orSame(there.toURI().toString(), cause) is SourceGone)
    }

    @Test
    fun `when it works after all the notice is cleared`() {
        val f = failures()
        repeat(3) { f.failed("a", "manifest.mpd", IOException("boom")) }

        f.worked("a")

        assertEquals(listOf<Pair<String, String?>>("a" to "it could not be read", "a" to null), tv.failures)
    }

    @Test
    fun `a source nobody can reach is told at once, and once`() {
        val f = failures()
        val cause = SourceUnreachable("192.0.2.7:8799", "the connection timed out after 20s")

        assertTrue(f.unreachable("a", "manifest.mpd", cause))
        assertFalse(f.unreachable("a", "manifest.mpd", cause))

        assertEquals(listOf("a" to cause.reason), tv.unreachable)
    }

    @Test
    fun `an unreachable source that works after all has its notice cleared`() {
        val f = failures()
        val cause = SourceUnreachable("x:1", "the connection was refused")
        f.unreachable("a", "manifest.mpd", cause)

        f.worked("a")

        assertEquals(listOf<Pair<String, String?>>("a" to cause.reason, "a" to null), tv.failures)
    }

    @Test
    fun `working with nothing told says nothing`() {
        failures().worked("a")

        assertTrue(tv.failures.isEmpty())
    }

    @Test
    fun `it plays, fails three times and works again, and then the card says no more of a failure`() {
        mapOf("audio/7.m4s" to StepKind.FETCHES_SOUND, "manifest.mpd" to StepKind.MADE_READY).forEach { (what, step) ->
            val f = failures()
            plays("a")
            repeat(3) { f.failed("a", what, IOException("boom")) }
            assertEquals(listOf(step), failedSteps)

            f.worked("a")

            assertEquals(what, emptyList<StepKind>(), failedSteps)
            assertTrue(what, card.steps.first { it.kind == step }.state is StepState.Done)
        }
    }

    @Test
    fun `a source that is reached again is off the card too`() {
        val f = failures()
        plays("a")
        f.unreachable("a", "audio/7.m4s", SourceUnreachable("x:1", "the connection was refused"))
        assertEquals(listOf(StepKind.FETCHES_SOUND), failedSteps)

        f.worked("a")

        assertEquals(emptyList<StepKind>(), failedSteps)
    }

    @Test
    fun `other pieces that come end a failure only once nothing has failed for ten seconds`() {
        val f = failures()
        plays("a")
        repeat(3) { f.failed("a", "x7.ts", IOException("boom")) }

        clock += 9_000
        f.goesOn("a")
        f.failed("a", "x7.ts", IOException("boom"))
        clock += 9_000
        f.goesOn("a")
        assertEquals("it failed again meanwhile", listOf(StepKind.FETCHES_SOUND), failedSteps)

        clock += 1_000
        f.goesOn("a")
        assertEquals(emptyList<StepKind>(), failedSteps)
        assertEquals("a" to null, tv.failures.last())
    }
}
