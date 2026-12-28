package com.dewijones92.totum.karaoke

import com.dewijones92.totum.domain.KaraokeSongId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** A made-up page with made-up words. */
class SungWordsTest {

    private var song = ""
    private val page = KaraokePage({ "songs.example/sing" }) { there ->
        KaraokeAnswer.Ok(if (there.value.endsWith("index.json")) INDEX else song)
    }

    private suspend fun words(kind: KaraokeFileKind = KaraokeFileKind.SOUND) =
        page.words(requireNotNull(KaraokeSongId.parse("tin-boat")), kind)

    private fun line(vararg syllables: String) =
        """{"place":"upper","dots":[],"syllables":[${syllables.joinToString()}]}"""

    private fun written(vararg lines: String, files: String = "") = """{"format":1,"files":[$files],"speeds":{
        "slow":{"lines":[${line(BOAT)}]},"normal":{"lines":[${lines.joinToString()}]}}}"""

    @Test
    fun `a line of the page has its syllables with times, readings, spaces and pauses`() = runTest {
        song = written(
            line(
                """{"char":"錫","pinyin":"xī","start":1.0,"end":1.5,"notes":[[1.0,1.5,60]]}""",
                """{"char":"船","pinyin":"chuán","start":1.5,"end":2.25,"gap":true}""",
            ),
            line("""{"char":"tin","start":3,"end":3.5,"space":true}""", """{"char":"boat","start":3.5,"end":4}"""),
        )

        val lines = requireNotNull(words().orNull())

        assertEquals(listOf("錫船", "tin boat"), lines.map { it.text })
        assertEquals(
            listOf(
                SungPart("錫", 1_000, 1_500, reading = "xī"),
                SungPart("船", 1_500, 2_250, reading = "chuán", pauseBefore = true),
            ),
            lines.first().parts,
        )
        assertEquals(listOf(1_000L to 2_250L, 3_000L to 4_000L), lines.map { it.startMs to it.endMs })
    }

    @Test
    fun `a line that cannot be sung is left out, and a song without words has none`() = runTest {
        song = written(
            """{"syllables":[]}""",
            line("""{"char":"no time"}"""),
            line("""{"char":"","start":1,"end":2}"""),
            line("""{"char":"b","start":2,"end":3}""", """{"char":"a","start":1,"end":2}"""),
            line(BOAT),
        )
        assertEquals(listOf("boat"), words().orNull()?.map { it.text })

        song = """{"format":1,"files":[]}"""
        assertEquals(emptyList<SungLine>(), words().orNull())
        song = """{"format":2}"""
        assertEquals(KaraokeAnswer.No(KaraokeProblem.NEWER_THAN_THIS_APP), words())
    }

    @Test
    fun `a film with something before the song has its words later, and the sound has not`() = runTest {
        song = written(line(BOAT), files = FILM)

        assertEquals(listOf(5_500L), words(KaraokeFileKind.FILM).orNull()?.map { it.startMs })
        assertEquals(listOf(1_000L), words(KaraokeFileKind.SOUND).orNull()?.map { it.startMs })
    }

    @Test
    fun `the colour crosses a syllable evenly and waits at its edge until the next one`() {
        val line = SungLine(listOf(SungPart("tin", 1_000, 1_400), SungPart("boat", 2_000, 3_000)))

        val sung = listOf(0L, 1_000, 1_100, 1_400, 1_999, 2_000, 2_250, 3_000, 9_000).map(line::sungAt)

        assertEquals(listOf(0f, 0f, 0.25f, 1f, 1f, 1f, 1.25f, 2f, 2f), sung)
    }

    @Test
    fun `a line of which only the start is known takes its colour at once`() {
        val line = SungLine.allAtOnce("six blue lamps", 4_000)

        assertEquals(listOf(0f, 1f, 1f), listOf(3_999L, 4_000, 60_000).map(line::sungAt))
        assertEquals(4_300L, line.later(300).startMs)
    }

    private companion object {
        const val BOAT = """{"char":"boat","start":1,"end":2}"""
        const val INDEX = """{"format":1,"songs":[{"id":"tin-boat","title":{"zh":"錫船","en":"Tin boat"},
            "credit":{"zh":"無名","en":"Nobody"},"seconds":9,"picture":"a.jpg","data":"a.json"}]}"""
        const val FILM = """{"address":"a.mp4","bytes":9,"type":"video/mp4","kind":"film","content":"withSinger",
            "speed":"normal","key":"original","songStartsAt":4.5}"""
    }
}
