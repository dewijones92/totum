package com.dewijones92.totum.data.words

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.radio.songKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

public sealed interface WordsShown {
    /** [nudgeMs] later than written down; [others] are the ones a person may take instead. */
    public data class Shown(val words: SongWords, val nudgeMs: Long, val others: List<SongWords>) : WordsShown
    public data class Ask(val among: List<SongWords>) : WordsShown

    /** None that fits. [others] are of the same song, but of a recording of quite another length. */
    public data class Nothing(val others: List<SongWords> = emptyList()) : WordsShown
    public data class Failed(val detail: String, val retryAfterS: Long?) : WordsShown
}

/** What a person said about the words of one song. Without [id] none fitted of those Totum asked about. */
@Serializable
public data class WordsChoice(val id: Long? = null, val nudgeMs: Long = 0)

public interface WordsChoices {
    public fun of(key: String): WordsChoice?
    public fun put(key: String, choice: WordsChoice)
}

public class SongWordsFinder(private val source: WordsSource, private val choices: WordsChoices) {
    /** Two quick taps are written in the order of the taps. */
    private val oneAfterAnother = Mutex()

    public suspend fun find(song: SongAsked): WordsShown = withContext(Dispatchers.IO) { look(song) }

    private suspend fun look(song: SongAsked): WordsShown {
        val key = song.key
        if (key == null) {
            log(song, "nobody is credited, so it is not looked for")
            return WordsShown.Nothing()
        }
        val found = when (val answer = source.search(song)) {
            is WordsAnswer.Failed -> {
                log(song, "no answer: ${answer.detail} [asked for quiet for ${answer.retryAfterS} s]")
                return WordsShown.Failed(answer.detail, answer.retryAfterS)
            }
            is WordsAnswer.Found -> answer.all.filter { songKey(it.title, it.artist) == key }
        }
        val said = choices.of(key)
        val chosen = found.firstOrNull { it.id == said?.id }
        val byLength = found.pickFor(song)
        val noneFits = said != null && said.id == null
        val pick = when {
            chosen != null -> WordsPick.Sure(chosen)
            noneFits && byLength is WordsPick.Ask -> found.filterNot { it.isTimed }.pickFor(song)
            else -> byLength
        }
        val before = said.told(stillThere = chosen != null)
        val timed = found.count { it.isTimed }
        log(song, "${found.size} by name, $timed timed -> ${pick.told(song)} [chosen before: $before]")
        return when (pick) {
            WordsPick.Nothing -> WordsShown.Nothing(others = found.filter { it.isTimed })
            is WordsPick.Ask -> WordsShown.Ask(pick.among)
            is WordsPick.Sure -> WordsShown.Shown(
                words = pick.words,
                nudgeMs = said?.nudgeMs?.takeIf { said.id == pick.words.id } ?: 0,
                others = found.filter { it.isTimed && it.id != pick.words.id },
            )
        }
    }

    /** Words of another recording need another nudge, so a choice starts at none. */
    public suspend fun choose(song: SongAsked, words: SongWords) {
        keep(song, WordsChoice(words.id))
        log(song, "a person chose ${words.told(song)}")
    }

    /** None of those asked about fit, so Totum does not ask again. Words of exactly this length are still shown. */
    public suspend fun chooseNone(song: SongAsked) {
        keep(song, WordsChoice())
        log(song, "a person said that none fit")
    }

    public suspend fun nudge(song: SongAsked, words: SongWords, nudgeMs: Long) {
        keep(song, WordsChoice(words.id, nudgeMs))
        log(song, "${words.told(song)} now come $nudgeMs ms later")
    }

    private suspend fun keep(song: SongAsked, choice: WordsChoice) {
        val key = song.key ?: return
        oneAfterAnother.withLock { withContext(Dispatchers.IO) { choices.put(key, choice) } }
    }

    private fun WordsChoice?.told(stillThere: Boolean): String = when {
        this == null -> "no"
        id == null -> "none of them"
        else -> "yes, nudged $nudgeMs ms, still there=$stillThere"
    }

    private fun WordsPick.told(song: SongAsked): String = when (this) {
        is WordsPick.Sure -> words.told(song)
        is WordsPick.Ask -> "${among.size} to ask about"
        WordsPick.Nothing -> "nothing"
    }

    private fun SongWords.told(song: SongAsked): String =
        "words with ${lines.size} timed lines, ${apartFrom(song) ?: "unknown"} ms apart in length"

    /** Without the title or LRCLIB's number, which anybody can look up. The player logs which item it asked for. */
    private fun log(song: SongAsked, what: String) =
        Diag.log("words", "dewidebug words of a song of ${song.lengthMs} ms: $what")
}

/** For each song's name a number and a nudge, and no words. */
public class FileWordsChoices(private val file: File) : WordsChoices {
    private val json = Json { ignoreUnknownKeys = true }
    private var all: Map<String, WordsChoice>? = null

    @Synchronized
    override fun of(key: String): WordsChoice? = read()[key]

    @Synchronized
    override fun put(key: String, choice: WordsChoice) {
        val next = read() + (key to choice)
        all = next
        try {
            file.writeTextReplacing(json.encodeToString(next))
        } catch (e: IOException) {
            Diag.warn("words", "dewidebug the choice could not be kept", e)
        }
    }

    private fun read(): Map<String, WordsChoice> = all ?: load().also { all = it }

    private fun load(): Map<String, WordsChoice> = try {
        if (file.exists()) json.decodeFromString(file.readText()) else emptyMap()
    } catch (e: SerializationException) {
        // Without its message, which quotes the file, and that has the names of songs in it.
        Diag.warn("words", "dewidebug the choices could not be read; they start again [${e::class.simpleName}]")
        file.keepAsideUnreadable("words", "the choices could not be read")
        emptyMap()
    } catch (e: IOException) {
        Diag.warn("words", "dewidebug the choices could not be read", e)
        file.keepAsideUnreadable("words", "the choices could not be read")
        emptyMap()
    }
}
