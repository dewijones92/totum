package com.dewijones92.totum.data.digest

import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.transcript.Cue
import org.junit.Assert.assertEquals
import org.junit.Test

class DigestFitTest {

    private val cues = (0 until 400).map { Cue(it * 20_000L, it * 20_000L + 1000, "line number $it of the talk") }

    private fun kept(blocks: Int, fromHome: Boolean = false) =
        StoredDigest(TranscriptDigest(listOf("A line."), emptyList()), at = 1, blocks = blocks, fromHome = fromHome)

    @Test
    fun `a summary agrees with a transcript of the same length`() {
        assertEquals(DigestCheck(keptBlocks = 400, blocksHere = 400), kept(400).checkAgainst(cues))
        assertEquals(DigestFit.AGREES, kept(400).checkAgainst(cues).fit)
    }

    @Test
    fun `twenty blocks in four hundred is as far as it may be off, one more is another version`() {
        listOf(true, false).forEach { fromHome ->
            assertEquals(DigestFit.AGREES, kept(380, fromHome).checkAgainst(cues).fit)
            assertEquals(DigestFit.AGREES, kept(420, fromHome).checkAgainst(cues).fit)
            assertEquals(DigestFit.ANOTHER_VERSION, kept(379, fromHome).checkAgainst(cues).fit)
            assertEquals(DigestFit.ANOTHER_VERSION, kept(421, fromHome).checkAgainst(cues).fit)
        }
    }

    @Test
    fun `a short transcript may be off by two blocks`() {
        assertEquals(DigestFit.AGREES, kept(12).checkAgainst(cues.take(10)).fit)
        assertEquals(DigestFit.ANOTHER_VERSION, kept(13).checkAgainst(cues.take(10)).fit)
    }

    @Test
    fun `an old summary with no count kept is read and not compared`() {
        val old = AskJson.decodeFromString(
            StoredDigest.serializer(),
            """{"digest":{"tldr":["A line."],"chapters":[]},"at":1}""",
        )

        assertEquals(kept(0), old)
        assertEquals(DigestFit.NOT_COMPARED, old.checkAgainst(cues).fit)
    }

    @Test
    fun `nothing is compared with a transcript that has no lines`() {
        assertEquals(DigestFit.NOT_COMPARED, kept(400).checkAgainst(emptyList()).fit)
    }
}
