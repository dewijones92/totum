package com.dewijones92.totum.data.rss

import com.dewijones92.totum.common.ClockText
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FeedDates
import com.dewijones92.totum.common.SafeXml
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.labels.NamedPerson
import com.dewijones92.totum.data.xml.childElements
import com.dewijones92.totum.data.xml.firstChildElement
import com.dewijones92.totum.data.xml.firstChildText
import com.dewijones92.totum.domain.Chapter
import org.w3c.dom.Element
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Result of parsing feed XML. */
public sealed interface RssParseResult {
    public data class Success(val feed: ParsedFeed) : RssParseResult
    public data class Failure(val detail: String) : RssParseResult
}

/** An RSS 2.0 podcast feed, as found in the wild. */
public data class ParsedFeed(
    val title: String,
    /**
     * The channel's `itunes:author` — the network or publisher behind the show, which is a
     * different fact from [title] and the one most feeds actually set. Episodes carry their own
     * (often absent), so this is the fallback every episode shares.
     */
    val author: String?,
    val description: String?,
    val websiteUrl: String?,
    val episodes: List<ParsedEpisode>,
    val imageUrl: String? = null,
)

public data class ParsedEpisode(
    val guid: String?,
    val title: String,
    val author: String?,
    val enclosureUrl: String?,
    val publishedAt: Instant?,
    val duration: Duration?,
    val description: String?,
    val imageUrl: String?,
    val chapters: List<Chapter> = emptyList(),
    /** Podcasting 2.0 remote chapters URL (`<podcast:chapters url=…>`); fetched if no inline chapters. */
    val chaptersUrl: String? = null,
    val transcripts: List<ParsedTranscript> = emptyList(),
    val availableUntil: Instant? = null,
    /** Who is in it (`<podcast:person>`): the episode's own list, or the show's when the episode has none. */
    val people: List<NamedPerson> = emptyList(),
    val isTrailer: Boolean = false,
)

public data class ParsedTranscript(val url: String, val type: String?, val language: String?)

/**
 * Parses RSS 2.0 podcast feeds (with the usual iTunes extensions) via the
 * platform DOM parser — available identically on the JVM and Android.
 * Tolerant by design: a feed needs a channel title to be usable; anything
 * else missing degrades to null rather than failing the feed.
 */
public class RssParser {

    public fun parse(xml: String): RssParseResult {
        val document = runCatching {
            SafeXml.parse(
                "RssParser",
                xml,
                SafeXml.Doctype.DECLARATION_ONLY,
            )
        }.getOrElse { return RssParseResult.Failure("Not parseable XML: ${it.message}") }

        val channel = document.documentElement
            ?.takeIf { it.tagName == "rss" }
            ?.firstChildElement("channel")
            ?: return RssParseResult.Failure("Not an RSS document")

        val title = channel.firstChildText("title")
            ?: return RssParseResult.Failure("Feed has no channel title")

        val unreadable = UnreadableDates()
        val everyWeek = channel.people()
        val episodes = channel.childElements("item").map { it.toEpisode(unreadable, everyWeek) }
        reportUnreadableDates(title, episodes.size, unreadable)

        return RssParseResult.Success(
            ParsedFeed(
                title = title,
                author = channel.firstChildText("itunes:author") ?: channel.firstChildText("author"),
                description = channel.firstChildText("description"),
                websiteUrl = channel.firstChildText("link"),
                episodes = episodes,
                imageUrl = channel.itunesImage() ?: channel.firstChildElement("image")?.firstChildText("url"),
            ),
        )
    }

    private fun Element.toEpisode(
        unreadable: UnreadableDates,
        everyWeek: List<NamedPerson>,
    ): ParsedEpisode = ParsedEpisode(
        guid = firstChildText("guid"),
        title = firstChildText("title") ?: UNTITLED_EPISODE,
        author = firstChildText("itunes:author") ?: firstChildText("author"),
        enclosureUrl = firstChildElement("enclosure")?.getAttribute("url")?.ifBlank { null },
        publishedAt = firstChildText("pubDate")?.let(unreadable::read),
        duration = firstChildText("itunes:duration")?.let(::parseItunesDurationOrNull),
        description = firstChildText("description"),
        imageUrl = itunesImage(),
        chapters = parseChapters(),
        chaptersUrl = firstChildElement("podcast:chapters")?.getAttribute("url")?.ifBlank { null },
        transcripts = childElements("podcast:transcript").mapNotNull { element ->
            element.getAttribute("url").trim().ifBlank { null }?.let { url ->
                ParsedTranscript(
                    url,
                    element.getAttribute("type").ifBlank { null },
                    element.getAttribute("language").ifBlank { null },
                )
            }
        },
        people = people().ifEmpty { everyWeek },
        isTrailer = firstChildText("itunes:episodeType").equals("trailer", ignoreCase = true),
    )

    /** Without a role a person is a host; that is what the tag's own rules say. */
    private fun Element.people(): List<NamedPerson> = childElements("podcast:person").mapNotNull { person ->
        val name = person.textContent.trim().ifBlank { null } ?: return@mapNotNull null
        NamedPerson(name, person.getAttribute("role").trim().ifBlank { "host" })
    }

    private fun Element.itunesImage(): String? =
        firstChildElement("itunes:image")?.getAttribute("href")?.trim()?.ifBlank { null }

    /** Inline Podlove Simple Chapters: `<psc:chapters><psc:chapter start=".." title=".."/>…`. */
    private fun Element.parseChapters(): List<Chapter> {
        val container = firstChildElement("psc:chapters") ?: return emptyList()
        return container.childElements("psc:chapter").mapNotNull { chapter ->
            val start = parseNptOrNull(chapter.getAttribute("start")) ?: return@mapNotNull null
            val title = chapter.getAttribute("title").trim().ifBlank { null } ?: return@mapNotNull null
            Chapter(start, title)
        }
    }

    /** Normal Play Time ("HH:MM:SS(.mmm)" / "MM:SS" / seconds); allows 0, since chapters start at 0. */
    private fun parseNptOrNull(text: String): Duration? =
        ClockText.seconds(text)?.takeIf { it >= 0 && it.isFinite() }?.seconds

    /** iTunes duration comes as "HH:MM:SS", "MM:SS", or plain seconds; must be positive. */
    private fun parseItunesDurationOrNull(text: String): Duration? =
        ClockText.seconds(text)?.takeIf { it > 0 && it.isFinite() }?.seconds

    private class UnreadableDates {
        var count = 0
            private set
        var first: String? = null
            private set

        fun read(text: String): Instant? {
            val date = FeedDates.parse(text)
            if (date == null) {
                count++
                if (first == null) first = text
            }
            return date
        }
    }

    private val reportedFeeds = ConcurrentHashMap.newKeySet<String>()

    private fun reportUnreadableDates(feed: String, episodes: Int, unreadable: UnreadableDates) {
        val first = unreadable.first ?: return
        if (!reportedFeeds.add(feed)) return
        Vitals.add("rss.feedsWithUnreadableDates")
        Diag.log(
            "podcast",
            "dewidebug feed \"$feed\": ${unreadable.count} of $episodes episode date(s) could not be read; " +
                "the first was \"${first.take(SAMPLE_CHARS)}\"; those episodes stay undated and sort last",
        )
    }

    private companion object {
        const val UNTITLED_EPISODE = "Untitled episode"
        const val SAMPLE_CHARS = 60
    }
}
