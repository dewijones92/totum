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
 * One way to read a label. Only a [shown] one reaches a screen: right 95 times in 100 on examples that were written
 * after the rule, and seen there often enough to mean something. The others say nothing, and the tests count them
 * (ADR 343).
 */
internal enum class LabelRule(val by: LabelSource, val shown: Boolean) {
    GUEST_IN_THE_FEED(LabelSource.SHOW, shown = true),
    SEVERAL_IN_THE_TITLE(LabelSource.DESCRIPTION, shown = true),
    SEVERAL_IN_THE_WORDS(LabelSource.DESCRIPTION, shown = false),
    CALLED_A_CLIP(LabelSource.DESCRIPTION, shown = true),
    TAKEN_FROM_A_LINK(LabelSource.DESCRIPTION, shown = false),
    LINK_TO_THE_WHOLE(LabelSource.DESCRIPTION, shown = false),
}

/**
 * Reads labels from the words of an item's maker (ADR 343). A wrong label is worse than none, so what no proven rule
 * knows stays unsaid. "One person" is never said: that nobody else is named proves nothing.
 */
public object LabelJudge {
    /** Raise it with every change of a rule. */
    public const val RULES: Int = 2

    /** What each source says, silence included: a maker can change the words, and then the old answer has to go. */
    public fun judge(words: MakersWords): Map<LabelSource, Said> {
        val found = found(words, LabelRule.entries.filter { it.shown })
        return listOf(LabelSource.SHOW, LabelSource.DESCRIPTION).associateWith { by ->
            val said = found.filterKeys { it.by == by }.values
            Said(said.firstNotNullOfOrNull { it.voices }, said.firstNotNullOfOrNull { it.clip })
        }
    }

    internal fun found(words: MakersWords, rules: List<LabelRule> = LabelRule.entries): Map<LabelRule, Said> {
        val plain = words.copy(description = words.description?.let(::plainWords))
        return rules.mapNotNull { rule -> rule.says(plain)?.let { rule to it } }.toMap()
    }

    private fun LabelRule.says(words: MakersWords): Said? = when (this) {
        LabelRule.GUEST_IN_THE_FEED -> SEVERAL.takeIf { SeveralVoices.inTheFeed(words) }
        LabelRule.SEVERAL_IN_THE_TITLE -> SEVERAL.takeIf { SeveralVoices.inTheTitle(words) }
        LabelRule.SEVERAL_IN_THE_WORDS -> SEVERAL.takeIf { SeveralVoices.inTheWords(words) }
        LabelRule.CALLED_A_CLIP -> Said(clip = Clip.Of()).takeIf { CalledAClip.isSo(words) }
        LabelRule.TAKEN_FROM_A_LINK -> CutFromALonger.takenFrom(words)?.let { Said(clip = it) }
        LabelRule.LINK_TO_THE_WHOLE -> CutFromALonger.of(words)?.let { Said(clip = it) }
    }

    private val SEVERAL = Said(voices = Voices.SEVERAL)
}

private object SeveralVoices {
    /** Only a guest counts: many feeds name all their hosts every week, also when one of them talks alone. */
    fun inTheFeed(words: MakersWords): Boolean {
        if (words.isTrailer || ALONE.containsMatchIn(words.all())) return false
        val hosts = words.people.filter { it.role.lowercase() in HOSTS }.mapTo(HashSet()) { it.name }
        val guests = words.people.filter { it.role.lowercase() == GUEST }.mapTo(HashSet()) { it.name } - hosts
        return guests.isNotEmpty() && hosts.size + guests.size > 1
    }

    fun inTheTitle(words: MakersWords): Boolean =
        !ALONE.containsMatchIn(words.all()) && !ABOUT_TALKING.containsMatchIn(words.title) &&
            (PANEL.containsMatchIn(words.title) || !words.title.isInTitleCase() && talks(words.title, words.maker))

    /** Where the word for talking has a capital, all words do, and then a capital does not show who is a person. */
    private fun String.isInTitleCase(): Boolean = TALKS_IN_ENGLISH.find(this)?.let { found ->
        WORD.findAll(found.value).first { it.value.length >= A_REAL_WORD }.value.first().isUpperCase()
    } == true

    fun inTheWords(words: MakersWords): Boolean = !ALONE.containsMatchIn(words.all()) &&
        sentences(words.description.orEmpty()).any { !ELSEWHERE.containsMatchIn(it) && says(it, words.maker) }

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
    private const val A_REAL_WORD = 4
    private const val SOMEBODY = """(?:(?:my|our|the|a|an)\s+(?:[\p{L}\p{N}]+\s+){0,3})?(?-i:\p{Lu})"""
    private const val ENGLISH = """in conversation with|(?:conversation|interview|chat) with|interviews|joined by|""" +
        """(?:talks?|talking|speaks?|speaking|chats?|chatting) (?:to|with)|sits? down with|sat down with"""

    /** "To talk to Anyone" does not say that it happens here. */
    private const val NOT_TO = """(?<!\bto )"""
    private val TALKS_IN_ENGLISH = Regex("""$NOT_TO\b(?:$ENGLISH)\s*$SOMEBODY""", RegexOption.IGNORE_CASE)
    private val TALKS = Regex(
        """$NOT_TO\b(?:$ENGLISH|spricht mit|sprechen mit|im gespräch mit|zu gast:|charlamos con|hablamos con|""" +
            """entrevista (?:a|con)|entretien avec|reçoit|yn holi|yn sgwrsio (?:efo|gyda|â))\s*$SOMEBODY""",
        RegexOption.IGNORE_CASE,
    )

    /** No hyphen after them: "Panel-beating". */
    private val PANEL = Regex(
        """^\W*(?:panel|round[- ]?table|debate)\b\s*[|:—–]|\bpanel discussion\b|\bfull debate\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Advice about talking is most often one person who gives it. */
    private val ABOUT_TALKING = Regex(
        """\b(?:how (?:not )?to|tips|guide to|ways to|secrets of|rules (?:for|of)|mistakes)\b""",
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

private fun MakersWords.lines() = description.orEmpty().trim().lines()

private val NOT_CUT = Regex(
    """\bfrom nowhere\b|\bnot (?:a )?(?:cut|clip|clipped|taken|an? (?:excerpt|extract))\b""",
    RegexOption.IGNORE_CASE,
)

/** The maker calls it a clip, in the title or in the first words. */
private object CalledAClip {
    fun isSo(words: MakersWords): Boolean {
        val lines = words.lines()
        return lines.none { NOT_CUT.containsMatchIn(it) } &&
            (TITLE.containsMatchIn(words.title) || beginsSo(lines.first().split(SENTENCE_END).first()))
    }

    /** Songs are "taken from" an album and readings are extracts from a book, and both are whole. */
    private fun beginsSo(sentence: String): Boolean {
        val fromSomethingRecorded = CUT_FROM.containsMatchIn(sentence) && namesARecording(sentence)
        return (CLIP_FROM.containsMatchIn(sentence) || fromSomethingRecorded) &&
            !WHOLE_BY_ITSELF.containsMatchIn(sentence)
    }

    /** "Taken from Paper Boats, watch the video here": only what stands before the comma is what it was taken from. */
    private fun namesARecording(sentence: String): Boolean {
        val recorded = RECORDED.find(sentence) ?: return false
        return recorded.range.first < (NEXT_PART.find(sentence)?.range?.first ?: sentence.length)
    }

    private const val SIZE =
        """^(?:(?:an?|the|our|my|best|short|little|quick|[\p{L}\p{N}]+ minutes?|[\p{L}\p{N}]+ seconds?)\s+){0,3}"""
    private val SENTENCE_END = Regex("""(?<=[.!?])\s+""")
    private val TITLE = Regex(
        """^\W*(?:clip|excerpt|extract|snippet|highlight)\s*:|[(\[](?:clip|excerpt|extract|highlights?)[)\]]\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val CLIP_FROM = Regex(
        """$SIZE(?:clip|extract|excerpt|snippet)\s+(?:out of|(?:out )?from)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Words that are said of cloth, plants and songs as well, so something recorded has to stand beside them. */
    private val CUT_FROM = Regex(
        """$SIZE(?:clip|extract|excerpt|snippet|cut|clipped|snipped|taken|pulled|lifted)\s+""" +
            """(?:out\s+)?(?:from|of)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val NEXT_PART = Regex(
        """[,;]|\s[-–—|]\s|\s(?:in (?:this|my|our)|to|for|with|by|that|which|as|is|was|then|while|when)\s""",
        RegexOption.IGNORE_CASE,
    )

    /** "Our stream" is a recording. "Stream now" is what a song asks for. */
    private const val A_STREAM =
        """\b(?:our|my|the|an?|his|her|their|this|last|[\p{L}\p{N}]+['’]s)\s+(?:[\p{L}\p{N}'’&-]+\s+){0,4}""" +
            """streams?\b(?!\s*(?::|(?:now|here|it|on|today|everywhere)\b))"""
    private val RECORDED = Regex(
        """\b(?:episode|interview|live ?stream|talk|lecture|video|podcast|show|conversation|chat|""" +
            """discussion|debate|panel(?!s? of)|ama|q&a|webinar|meeting|forum|tutorial|lesson|(?<!of )course|""" +
            """recording|round-?table|round-up|briefing|sermon|workshop|broadcast|programme|review)s?\b|""" +
            """\bep ?\d|$A_STREAM|""" +
            """https?://(?:www\.|m\.)?(?:youtube\.com/watch|youtu\.be/)""",
        RegexOption.IGNORE_CASE,
    )
    private val WHOLE_BY_ITSELF = Regex(
        """\b(?:albums?|(?-i:EP)|lp|singles?|soundtrack|score|mixtape|books?|novels?|memoirs?|diar(?:y|ies)|""" +
            """letters?|poems?|chapters?|magazine|newspaper|articles?)\b""",
        RegexOption.IGNORE_CASE,
    )
}

private object CutFromALonger {
    private class Link(val id: String, val atMs: Long?, val line: Int)

    /** The one longer video that the words say this is from. */
    fun of(words: MakersWords): Clip.Of? = theOne(words) { links, lines ->
        links.filter { namesTheWhole(it, lines) }.ifEmpty { links.takeIf { timed(it, lines) }.orEmpty() }
    }

    /** The same, only where the words right before the link say that this was taken or cut from it. */
    fun takenFrom(words: MakersWords): Clip.Of? = theOne(words) { links, lines ->
        links.filter { CUT.containsMatchIn(it.saidBefore(lines)) }
    }

    private fun theOne(words: MakersWords, choose: (List<Link>, List<String>) -> List<Link>): Clip.Of? {
        val lines = words.lines()
        if (lines.any { NOT_CUT.containsMatchIn(it) }) return null
        val links = lines.flatMapIndexed { at, line -> linksIn(line, at) }.filter { it.id != words.id.value }
        val full = choose(links, lines)
        val id = full.map { it.id }.distinct().singleOrNull() ?: return null
        return Clip.Of(MediaItemId(id), full.firstNotNullOfOrNull { it.atMs })
    }

    /** The words before a link say what it is; a link alone on its line has them on the line above. */
    private fun Link.saidBefore(lines: List<String>): String {
        val before = lines[line].beforeALink()
        val above = lines.getOrNull(line - 1).orEmpty().takeIf { before.none(Char::isLetterOrDigit) }.orEmpty()
        return "$above $before".trim()
    }

    private fun namesTheWhole(link: Link, lines: List<String>): Boolean {
        val said = link.saidBefore(lines)
        return CUT.containsMatchIn(said) || WHOLE.containsMatchIn(said) && !ANOTHER.containsMatchIn(said)
    }

    /** One link, into the middle of a video that the words around it call the whole one, or the one this is from. */
    private fun timed(links: List<Link>, lines: List<String>): Boolean {
        val link = links.singleOrNull()?.takeIf { it.atMs != null } ?: return false
        val around = lines.subList(maxOf(0, link.line - LINES_ABOVE), link.line + 1).map { it.beforeALink() }
        return around.any { FROM.containsMatchIn(it) || WHOLE.containsMatchIn(it) } &&
            around.none { ANOTHER.containsMatchIn(it) }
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
    private val FROM = Regex("""^[^\p{L}\p{N}]*from\b""", RegexOption.IGNORE_CASE)

    /** The whole of something else: an earlier episode, or what somebody else made. */
    private val ANOTHER = Regex(
        """\b(?:last|previous|next|other|earlier|past)\b|\bnot mine\b|\b(?:she|he|they) (?:gave|did)\b|""" +
            """\b(?:her|his|their)\s+(?:full|whole|entire)""",
        RegexOption.IGNORE_CASE,
    )
}
