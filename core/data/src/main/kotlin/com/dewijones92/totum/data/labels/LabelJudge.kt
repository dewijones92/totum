package com.dewijones92.totum.data.labels

import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.Voices

public data class NamedPerson(val name: String, val role: String)

/** All that the maker of an item wrote about it, from an answer that was fetched anyway. */
public data class MakersWords(
    val id: MediaItemId,
    val title: String,
    val description: String? = null,
    val maker: String? = null,
    val people: List<NamedPerson> = emptyList(),
    val isTrailer: Boolean = false,
)

/**
 * Reads labels from the words of an item's maker (ADR 343). A wrong label is worse than none, so a rule is here only if
 * it is right 95 times in 100 on examples it was not written for, and what no rule knows stays unsaid. "One person" is
 * never said: that nobody else is named proves nothing.
 */
public object LabelJudge {
    /** Raise it with every change of a rule. */
    public const val RULES: Int = 1

    /** What the feed's own tags say, and what the title and the description say. Both are always there. */
    public fun judge(words: MakersWords): Map<LabelSource, Said> = mapOf(
        LabelSource.SHOW to Said(voices = Voices.SEVERAL.takeIf { SeveralVoices.inTheFeed(words) }),
        LabelSource.DESCRIPTION to Said(
            voices = Voices.SEVERAL.takeIf { SeveralVoices.inTheWords(words) },
            clip = CutFromALonger.of(words),
        ),
    )
}

private object SeveralVoices {
    /** Only a guest counts: many feeds name all their hosts every week, also when one of them talks alone. */
    fun inTheFeed(words: MakersWords): Boolean {
        if (words.isTrailer || ALONE.containsMatchIn(words.all())) return false
        val hosts = words.people.filter { it.role.lowercase() in HOSTS }.mapTo(HashSet()) { it.name }
        val guests = words.people.filter { it.role.lowercase() == GUEST }.mapTo(HashSet()) { it.name } - hosts
        return guests.isNotEmpty() && hosts.size + guests.size > 1
    }

    fun inTheWords(words: MakersWords): Boolean {
        if (ALONE.containsMatchIn(words.all())) return false
        return PANEL.containsMatchIn(words.title) || talks(words.title, words.maker) ||
            sentences(words.description.orEmpty()).any { !ELSEWHERE.containsMatchIn(it) && says(it, words.maker) }
    }

    private fun MakersWords.all() = "$title\n${description.orEmpty()}"

    private fun says(sentence: String, maker: String?): Boolean {
        val list = LIST.find(sentence) ?: return talks(sentence, maker)
        return list.groupValues[1].startsWith(GUEST, ignoreCase = true) ||
            list.groupValues[1].contains("panel", ignoreCase = true) || AND.containsMatchIn(sentence)
    }

    private fun talks(text: String, maker: String?): Boolean {
        val found = TALKS.find(text) ?: return false
        val with = WORD.find(text, found.range.last)?.value ?: return false
        return !maker.orEmpty().hasWord(with)
    }

    private fun sentences(text: String) = text.lineSequence().flatMap { it.split(SENTENCE_END) }

    private fun String.hasWord(word: String) = WORD.findAll(this).any { it.value.equals(word, ignoreCase = true) }

    private const val GUEST = "guest"
    private val HOSTS = setOf("host", "co-host", "cohost")
    private val WORD = Regex("""[\p{L}\p{N}]+""")
    private val AND = Regex(""",|\sand\s|\s&\s""", RegexOption.IGNORE_CASE)
    private val SENTENCE_END = Regex("""(?<=[.!?])\s+""")
    private val ALONE = Regex(
        """\b(?:just|only) me\b|\balone\b|\bis away\b|\bsolo\b|\bon my own\b|\b(?:with|to|by) ?myself\b|""" +
            """\bno interviews?\b""",
        RegexOption.IGNORE_CASE,
    )
    private const val SOMEBODY = """(?:(?:my|our|the|a|an)\s+(?:[\p{L}\p{N}]+\s+){0,3})?(?-i:\p{Lu})"""
    private val TALKS = Regex(
        """\b(?:in conversation with|(?:conversation|interview|chat) with|interviews|joined by|""" +
            """(?:talks?|talking|speaks?|speaking|chats?|chatting) (?:to|with)|sits? down with|sat down with|""" +
            """spricht mit|sprechen mit|im gespräch mit|zu gast:|charlamos con|hablamos con|entrevista (?:a|con)|""" +
            """entretien avec|reçoit|yn holi|yn sgwrsio (?:efo|gyda|â))\s*$SOMEBODY""",
        RegexOption.IGNORE_CASE,
    )
    private val PANEL = Regex(
        """^\W*(?:panel|round[- ]?table|debate)\b\s*[|:—-]|\bpanel discussion\b|\bfull debate\b""",
        RegexOption.IGNORE_CASE,
    )
    private val LIST = Regex(
        """^\W*(on the panel|panell?ists|guests?|hosts?|speakers?)\s*:\s*(?-i:\p{Lu})""",
        RegexOption.IGNORE_CASE,
    )

    /** What such a sentence tells is about something else. */
    private val ELSEWHERE = Regex(
        """\b(?:last (?:week|month|time|year)|previous(?:ly)?|next (?:week|month|time)|coming (?:up|soon)|upcoming|""" +
            """earlier|if you enjoyed|hear our|watch the|see also|also)\b|https?://""",
        RegexOption.IGNORE_CASE,
    )
}

private object CutFromALonger {
    private class Link(val id: String, val atMs: Long?, val line: Int)

    fun of(words: MakersWords): Clip? {
        val lines = words.description.orEmpty().trim().lines()
        if (lines.any { NOT_CUT.containsMatchIn(it) }) return null
        val links = lines.flatMapIndexed { at, line -> linksIn(line, at) }.filter { it.id != words.id.value }
        val full = links.filter { namesTheWhole(it, lines) }.ifEmpty { links.takeIf { timed(it, lines) }.orEmpty() }
        return when {
            full.distinctBy { it.id }.size == 1 ->
                Clip.Of(MediaItemId(full.first().id), full.firstNotNullOfOrNull { it.atMs })
            CUT_TITLE.containsMatchIn(words.title) || BEGINS_AS_CUT.containsMatchIn(lines.first()) -> Clip.Of()
            else -> null
        }
    }

    /** The words before a link say what it is; a link alone on its line has them on the line above. */
    private fun namesTheWhole(link: Link, lines: List<String>): Boolean {
        val before = lines[link.line].beforeALink()
        val above = lines.getOrNull(link.line - 1).orEmpty().takeIf { before.none(Char::isLetterOrDigit) }.orEmpty()
        val said = "$above $before".trim()
        val cut = CUT.containsMatchIn(said)
        return cut || WHOLE.containsMatchIn(said) && !ANOTHER.containsMatchIn(said)
    }

    /** One link, into the middle of a video that the words around it call the whole one, or the one this is from. */
    private fun timed(links: List<Link>, lines: List<String>): Boolean {
        val link = links.singleOrNull()?.takeIf { it.atMs != null } ?: return false
        val around = lines.subList(maxOf(0, link.line - LINES_ABOVE), link.line + 1).map { it.beforeALink() }
        return around.any { FROM.containsMatchIn(it) || WHOLE.containsMatchIn(it) } && around.none { ANOTHER.containsMatchIn(it) }
    }

    private fun linksIn(line: String, at: Int) = LINK.findAll(line).map { found ->
        Link(found.groupValues[1], placeIn(found.groupValues[2]), at)
    }

    private fun placeIn(query: String): Long? {
        val (hours, minutes, seconds) = PLACE.find(query)?.destructured ?: return null
        val s = (hours.toLongOrNull() ?: 0) * MINUTE * MINUTE + (minutes.toLongOrNull() ?: 0) * MINUTE +
            (seconds.toLongOrNull() ?: 0)
        return (s * MS).takeIf { it > 0 }
    }

    private fun String.beforeALink() = LINK.find(this)?.let { substring(0, it.range.first) } ?: this

    private const val MINUTE = 60L
    private const val MS = 1_000L
    private const val LINES_ABOVE = 2
    private val LINK = Regex(
        """https?://(?:www\.|m\.)?(?:youtube\.com/watch\?v=|youtu\.be/)([A-Za-z0-9_-]{11})([^\s)]*)""",
    )
    private val PLACE = Regex("""[?&]t=(?:(\d{1,3})h)?(?:(\d{1,4})m)?(?:(\d{1,6})s?)?""")

    /** At the start of a sentence only: "I made a whole video on them: <link>" names another video. */
    private val WHOLE = Regex(
        """(?:^[^\p{L}\p{N}]*|[.!?:|—–]\s+)""" +
            """(?:(?:watch|see|catch|hear|listen to|here's|here is|the|our|my)\s+){0,3}""" +
            """(?:(?:full|whole|entire|complete|uncut)(?:[ -]length)?\b(?:\s+[\p{L}\p{N}]+){0,2}?\s+""" +
            """(?:episode|interview|conversation|podcast|video|show|talk|lecture|debate|panel|concert|set|stream|""" +
            """discussion|chat|thing|evening|event|walk|session|programme|round-up|version)\b|""" +
            """full\s+[\p{L}\p{N}]+:)""",
        RegexOption.IGNORE_CASE,
    )
    private val CUT = Regex(
        """\b(?:cut|clip|clipped|snipped|taken|pulled|lifted|extract|excerpt|snippet|highlights?|minutes|seconds|""" +
            """scene|moment|bit|slice|taste)\s+(?:out\s+)?(?:from|of)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val BEGINS_AS_CUT = Regex(
        """^(?:(?:an?|the|our|my|best|short|little|quick|[\p{L}\p{N}]+ minutes?|[\p{L}\p{N}]+ seconds?)\s+){0,3}""" +
            """(?:cut|clip|clipped|snipped|taken|pulled|lifted|extract|excerpt|snippet)\s+(?:out\s+)?(?:from|of)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val CUT_TITLE = Regex(
        """^\W*(?:clip|excerpt|extract|snippet|highlight)\s*:|[(\[](?:clip|excerpt|extract|highlights?)[)\]]\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val FROM = Regex("""^[^\p{L}\p{N}]*from\b""", RegexOption.IGNORE_CASE)
    private val NOT_CUT = Regex(
        """\bfrom nowhere\b|\bnot (?:a )?(?:cut|clip|clipped|taken|an? (?:excerpt|extract))\b""",
        RegexOption.IGNORE_CASE,
    )

    /** The whole of something else: an earlier episode, or what somebody else made. */
    private val ANOTHER = Regex(
        """\b(?:last|previous|next|other|earlier|past)\b|\bnot mine\b|\b(?:she|he|they) (?:gave|did)\b|""" +
            """\b(?:her|his|their)\s+(?:full|whole|entire)""",
        RegexOption.IGNORE_CASE,
    )
}
