package com.dewijones92.totum.data.words

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.transcript.Cue
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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

    /** Each line of the log with the whole of its exception, as a report has it. */
    private suspend fun logged(act: suspend () -> Unit): List<String> {
        val lines = Collections.synchronizedList(mutableListOf<String>())
        val before = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, error -> lines += message + error?.stackTraceToString().orEmpty() }
        try {
            act()
        } finally {
            Diag.sink = before
        }
        return lines
    }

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
        assertEquals(WordsShown.Nothing(), finder(words(1, 200, title = "Another Song")).find(song))
    }

    @Test
    fun `when all timed words are of another length none is taken, and all are offered`() = runTest {
        val far = words(1, 260)
        val plain = words(2, 200, timed = false)

        assertEquals(WordsShown.Nothing(others = listOf(far)), finder(far).find(song))
        assertEquals(WordsShown.Shown(plain, 0, others = listOf(far)), finder(far, plain).find(song))

        finder(far).choose(song, far)
        assertEquals(WordsShown.Shown(far, 0, emptyList()), finder(far).find(song))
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
    fun `when a person says that none fits it is not asked again, and the others stay on offer`() = runTest {
        val near = words(1, 205)
        val plain = words(2, 200, timed = false)
        finder(near).chooseNone(song)

        assertEquals(WordsShown.Nothing(others = listOf(near)), finder(near).find(song))
        assertEquals(WordsShown.Shown(plain, 0, others = listOf(near)), finder(near, plain).find(song))

        finder(near).choose(song, near)
        assertEquals(WordsShown.Shown(near, 0, emptyList()), finder(near).find(song))
    }

    @Test
    fun `none for one recording does not hide the words of another that has their length`() = runTest {
        val album = words(1, 200)
        val video = song.copy(lengthMs = 206_000)
        finder(album).chooseNone(video)

        assertEquals(WordsShown.Nothing(others = listOf(album)), finder(album).find(video))
        assertEquals(WordsShown.Shown(album, 0, emptyList()), finder(album).find(song))
    }

    @Test
    fun `a chosen one that is gone gives way to the usual pick`() = runTest {
        finder(words(2, 205)).nudge(song, words(2, 205), 300)

        assertEquals(WordsShown.Shown(words(1, 200), 0, emptyList()), finder(words(1, 200)).find(song))
    }

    @Test
    fun `a choices file that cannot be read starts again, and the log does not quote it`() = runTest {
        file.writeText("""{"nobody|made up song": nonsense""")

        val told = logged { assertEquals(1L, (finder(words(1, 200)).find(song) as WordsShown.Shown).words.id) }

        assertTrue(told.joinToString("\n"), told.any { "could not be read" in it })
        told.forEach { assertTrue(it, "made up" !in it.lowercase() && "nobody" !in it.lowercase()) }
    }

    @Test
    fun `of two quick taps the later one is kept`() = runTest {
        val second = CountDownLatch(1)
        val kept = mutableListOf<Long>()
        val slowAtFirst = object : WordsChoices {
            override fun of(key: String): WordsChoice? = null
            override fun put(key: String, choice: WordsChoice) {
                if (choice.nudgeMs == 100L) second.await(LONG_ENOUGH_MS, TimeUnit.MILLISECONDS) else second.countDown()
                synchronized(kept) { kept += choice.nudgeMs }
            }
        }
        val finder = SongWordsFinder({ error("asked") }, slowAtFirst)

        listOf(100L, 200L).map { by -> launch { finder.nudge(song, words(1, 200), by) } }.joinAll()

        assertEquals(listOf(100L, 200L), kept)
    }

    @Test
    fun `the log says what was decided, and names neither the song nor its words nor their number`() = runTest {
        val lines = logged {
            val all = arrayOf(words(NUMBER, 200), words(NUMBER + 1, 205))
            finder(*all).find(song)
            finder(*all).choose(song, all[1])
            finder(*all).nudge(song, all[1], 300)
            finder(*all).find(song)
            finder(all[1]).find(song.copy(lengthMs = null))
            SongWordsFinder({ WordsAnswer.Failed("HTTP 500") }, FileWordsChoices(file)).find(song)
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

        assertEquals(WordsShown.Nothing(), finder.find(song.copy(artist = "")))
    }

    @Test
    fun `choices from before are read as they were, and damaged ones are kept aside before the next is written`() {
        file.writeText("""{"nobody made up song":{"id":3,"nudgeMs":250},"nobody other":{}}""")
        val before = FileWordsChoices(file)
        assertEquals(WordsChoice(3, 250), before.of("nobody made up song"))
        assertEquals(WordsChoice(), before.of("nobody other"))

        val half = """{"nobody made up song":{"id":3,"nud"""
        file.writeText(half)
        FileWordsChoices(file).put("nobody new", WordsChoice(4))

        val aside = folder.root.listFiles().orEmpty().filter { it.name.startsWith("choices.json.unreadable-") }
        assertEquals(listOf(half), aside.map { it.readText() })
        assertEquals(WordsChoice(4), FileWordsChoices(file).of("nobody new"))
    }

    private companion object {
        const val LONG_ENOUGH_MS = 300L
        const val NUMBER = 7_654_321L
    }
}
