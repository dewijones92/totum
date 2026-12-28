package com.dewijones92.totum.data.words

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.transcript.Cue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SongWordsFinderTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val song = SongAsked("Made Up Song (Official Video)", "Nobody", lengthMs = 200_000)
    private val file by lazy { File(folder.root, "choices.json") }

    private fun words(id: Long, seconds: Int?, title: String = "Made Up Song", timed: Boolean = true) = SongWords(
        id = id,
        title = title,
        artist = "Nobody",
        album = null,
        lengthMs = seconds?.let { it * 1_000L },
        lines = if (timed) listOf(Cue(1_000, 2_000, "la")) else emptyList(),
        plain = "la",
    )

    private fun finder(vararg all: SongWords) =
        SongWordsFinder({ WordsAnswer.Found(all.toList()) }, FileWordsChoices(file))

    @Test
    fun `the nearest length is taken by itself when it is within three seconds`() = runTest {
        val shown = finder(words(1, 190), words(2, 202), words(3, 197), words(4, 201)).find(song)

        assertEquals(4L, (shown as WordsShown.Shown).words.id)
        assertEquals(listOf(1L, 2L, 3L), shown.others.map { it.id })
    }

    @Test
    fun `a length that is only near is asked about, nearest first, and a far one is not offered`() = runTest {
        assertEquals(
            WordsShown.Ask(listOf(words(2, 205), words(1, 192))),
            finder(words(1, 192), words(2, 205), words(3, 260)).find(song),
        )
    }

    @Test
    fun `without a length nothing is taken by itself`() = runTest {
        val unknown = song.copy(lengthMs = null)

        assertEquals(WordsShown.Ask(listOf(words(1, 200))), finder(words(1, 200)).find(unknown))
        assertEquals(WordsShown.Ask(listOf(words(1, null))), finder(words(1, null)).find(song))
    }

    @Test
    fun `another song of the same length is never shown`() = runTest {
        assertEquals(WordsShown.Nothing, finder(words(1, 200, title = "Another Song")).find(song))
    }

    @Test
    fun `words without times fit any recording, and come after timed ones`() = runTest {
        val plain = words(1, 260, timed = false)

        assertEquals(WordsShown.Shown(plain, 0, emptyList()), finder(plain).find(song))
        assertEquals(WordsShown.Ask(listOf(words(2, 205))), finder(plain, words(2, 205)).find(song))
    }

    @Test
    fun `what a person chose stays, for every version of the song and after a restart`() = runTest {
        val all = arrayOf(words(1, 200), words(2, 205))
        finder(*all).choose(song, all[1])
        finder(*all).nudge(song, all[1], 300)

        val remaster = song.copy(title = "Made Up Song - Remastered 2011", lengthMs = 230_000)

        assertEquals(WordsShown.Shown(all[1], 300, listOf(all[0])), finder(*all).find(remaster))
        assertEquals(
            "other words begin without a nudge",
            0L,
            run {
                finder(*all).choose(song, all[0])
                (finder(*all).find(song) as WordsShown.Shown).nudgeMs
            },
        )
    }

    @Test
    fun `a chosen one that is gone gives way to the usual pick`() = runTest {
        finder(words(2, 205)).nudge(song, words(2, 205), 300)

        assertEquals(WordsShown.Shown(words(1, 200), 0, emptyList()), finder(words(1, 200)).find(song))
    }

    @Test
    fun `a choices file that cannot be read starts again`() = runTest {
        file.writeText("{ nonsense")

        assertEquals(1L, (finder(words(1, 200)).find(song) as WordsShown.Shown).words.id)
    }

    @Test
    fun `the log says what was decided, and names neither the song nor its words nor their number`() = runTest {
        val lines = mutableListOf<String>()
        val before = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
        try {
            val all = arrayOf(words(NUMBER, 200), words(NUMBER + 1, 205))
            finder(*all).find(song)
            finder(*all).choose(song, all[1])
            finder(*all).nudge(song, all[1], 300)
            finder(*all).find(song)
            finder(all[1]).find(song.copy(lengthMs = null))
            SongWordsFinder({ WordsAnswer.Failed("HTTP 500") }, FileWordsChoices(file)).find(song)
        } finally {
            Diag.sink = before
        }

        assertEquals(6, lines.size)
        val told = lines.joinToString("\n")
        assertTrue(told, "5000 ms apart" in told && "HTTP 500" in told)
        listOf("Made Up", "Nobody", "$NUMBER", "${NUMBER + 1}").forEach {
            assertTrue("$it is in: $told", !told.contains(it, ignoreCase = true))
        }
    }

    @Test
    fun `a song that nobody is credited for is not asked about`() = runTest {
        val finder = SongWordsFinder({ error("asked") }, FileWordsChoices(file))

        assertEquals(WordsShown.Nothing, finder.find(song.copy(artist = "")))
    }

    private companion object {
        const val NUMBER = 7_654_321L
    }
}
