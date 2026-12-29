package com.dewijones92.totum.data.radio

import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.SongOrigin
import java.text.Normalizer

/**
 * The same for every version of one song by one lead artist: the track, its video, a remaster, a sped-up one.
 * Null when nobody is credited, because then nothing says two songs are the same.
 */
public fun songKey(title: String, artist: String?): String? =
    leadArtistKey(artist)?.let { lead -> "$lead|${titleKey(title, lead)}" }

/** The song's name as it is written, without the artist and the notes of a version: what a search elsewhere needs. */
public fun titleForASearch(title: String, artist: String?): String {
    val wanted = titleKey(title, leadArtistKey(artist)).split(' ').toMutableList()
    val kept = title.split(SPACES).filter { word ->
        val same = words(folded(word)).split(' ').filter { it.isNotEmpty() }
        val isNext = same.isNotEmpty() && wanted.take(same.size) == same
        if (isNext) repeat(same.size) { wanted.removeAt(0) }
        isNext
    }
    if (wanted.isNotEmpty()) return title.trim()
    return kept.joinToString(" ").replace(AROUND_WORDS, "").ifEmpty { title.trim() }
}

public val MusicSong.songKey: String? get() = songKey(title, artist)

public fun List<MusicSong>.songKeys(): Set<String> = mapNotNullTo(LinkedHashSet()) { it.songKey }

/**
 * One version of each song, and none of a song in [taken]. The official track is kept before a video, a video
 * before a user's upload, and among equals the one whose title says nothing about a version.
 */
internal fun List<MusicSong>.oneVersionEach(taken: Set<String>): List<MusicSong> {
    val keyed = map { it to it.songKey }
    val best = keyed.groupBy({ it.second }, { it.first }).mapValues { (_, versions) -> versions.minWith(BEST_FIRST) }
    return keyed.filter { (song, key) -> key == null || (key !in taken && best[key] == song) }.map { it.first }
}

private val BEST_FIRST = compareBy<MusicSong>(
    {
        when (it.origin) {
            SongOrigin.Track -> 0
            SongOrigin.OfficialVideo, SongOrigin.Unlabelled -> 1
            is SongOrigin.Other -> 2
        }
    },
    { namesAVersion(it.title) },
)

private fun namesAVersion(title: String): Boolean = folded(title).let { words(it) != titleKey(title, lead = null) }

internal fun titleKey(title: String, lead: String?): String {
    val text = folded(title)
    val parts = withoutVersionNotes(text).split(BETWEEN_PARTS).map { it.trim() }.filter { it.isNotEmpty() }
    val later = parts.drop(1)
    val credited = lead != null && !later.all(ONLY_A_VERSION::matches) && isCredit(parts.first(), lead)
    val named = if (credited) later else parts
    val kept = named.filterIndexed { at, part -> at == 0 || !isVersionNote(part) }
    return words(kept.joinToString(" ", transform = ::withoutTrailingVersion))
        .ifEmpty { words(text) }
        .ifEmpty { title.trim().lowercase().replace(SPACES, " ") }
}

/** For a part after the song's name. Straight after the artist's, "Calabria Remix" or "Live in the Moment" is one. */
private fun isVersionNote(part: String): Boolean =
    ONLY_A_VERSION.matches(part) || SOMEONES_REMIX.containsMatchIn(part) || LIVE.containsMatchIn(part)

private fun isCredit(part: String, lead: String): Boolean = leadArtistKey(part) == leadArtistKey(folded(lead))

/** Lower case, with accents taken off Latin letters only: elsewhere a mark can be what tells two words apart. */
private fun folded(text: String): String {
    val plain = text.lowercase().replace(APOSTROPHES, "")
    val apart = Normalizer.normalize(plain, Normalizer.Form.NFKD).replace(LATIN_ACCENTS, "")
    return Normalizer.normalize(apart, Normalizer.Form.NFC)
}

private fun words(text: String): String = text
    .replace("&", " and ")
    .replace(SHARP_NOTE, "$1 sharp ")
    .replace("♭", " flat ")
    .replace(BETWEEN_WORDS, " ")
    .trim()

/** Takes out brackets that name a version, innermost first, and leaves the words of any other. */
private fun withoutVersionNotes(text: String): String {
    var left = text
    while (BRACKETED.containsMatchIn(left)) {
        left = left.replace(BRACKETED) { found ->
            val note = found.groupValues[1].trim()
            if (NOTE_OF_VERSION.containsMatchIn(note) || LIVE.containsMatchIn(note)) " " else " $note "
        }
    }
    return left
}

private fun withoutTrailingVersion(part: String): String {
    val credited = part.replace(CREDIT, "")
    return if (VERSION_PHRASE.matches(credited)) credited else credited.replace(TRAILING_VERSION, "")
}

private const val VERSION_WORDS =
    "official|videoclip|video|visuali[sz]er|audio|lyrics?|remaster(?:ed)?|remix(?:ed)?|mix|edit|version|mono|stereo|" +
        "sped up|slowed|reverb|nightcore|acoustic|instrumental|karaoke|demo|unplugged|re-?record(?:ed|ing)|extended|" +
        "tutorial|hd|hq|4k"

/** Words that say which version it is, but are no version on their own. */
private const val BESIDE_A_VERSION =
    "\\d+(?:st|nd|rd|th)?|anniversary|deluxe|original|single|album|radio|club|dance|music|piano|live|full|new|and|the"

private const val PHRASES =
    "(?:(?:official|music|lyrics?|hd|hq|4k)\\s+)+(?:video|audio|visuali[sz]er)|sped up|" +
        "slowed(?:\\s*(?:\\+|and|n)?\\s*reverb)?|(?:\\d{4}\\s+)?remaster(?:ed)?(?:\\s+\\d{4})?"

private val NOTE_OF_VERSION = Regex("\\b(?:$VERSION_WORDS)\\b|\\slive$|^(?:feat|ft|featuring|with)\\b")
private val ONLY_A_VERSION =
    Regex("(?:(?:$VERSION_WORDS|$BESIDE_A_VERSION)[\\s+&/,.]+)*(?:$VERSION_WORDS)(?:\\s+\\d{4})?")
private val SOMEONES_REMIX = Regex("\\bremix(?:ed)?(?:\\s+\\d{4})?$")
private val LIVE = Regex("^live$|^live\\s+(?:at|in|from|on|version|sessions?|performance|recording|\\d)")
private val VERSION_PHRASE = Regex(PHRASES)
private val TRAILING_VERSION = Regex("\\s+(?:$PHRASES)$")
private val CREDIT = Regex("\\s+(?:feat\\.|ft\\.?|featuring)\\s.+$")
private val BRACKETED = Regex("[(\\[\\{【]([^()\\[\\]\\{\\}【】]*)[)\\]\\}】]")
private val BETWEEN_PARTS = Regex("\\s(?:[\\-–—|]|//)\\s")
private val LATIN_ACCENTS = Regex("(?<=[a-z])[\\u0300-\\u036F]+")
private val APOSTROPHES = Regex("['’‘`´ʼ]")
private val SHARP_NOTE = Regex("(?<![a-z0-9])([a-g])[#♯]")
private val BETWEEN_WORDS = Regex("[^\\p{L}\\p{M}\\p{N}]+")
private val AROUND_WORDS = Regex("^$BETWEEN_WORDS|$BETWEEN_WORDS$")
private val SPACES = Regex("\\s+")
