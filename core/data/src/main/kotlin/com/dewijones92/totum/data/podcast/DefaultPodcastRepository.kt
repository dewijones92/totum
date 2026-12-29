package com.dewijones92.totum.data.podcast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.audiobook.ArchiveBooks
import com.dewijones92.totum.data.audiobook.ArchiveItemParser
import com.dewijones92.totum.data.bbc.BbcProgrammes
import com.dewijones92.totum.data.bbc.IblEpisodesParser
import com.dewijones92.totum.data.labels.LabelJudge
import com.dewijones92.totum.data.labels.MakersWords
import com.dewijones92.totum.data.net.ConditionalFetch
import com.dewijones92.totum.data.net.FeedValidators
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.data.rss.ParsedEpisode
import com.dewijones92.totum.data.rss.ParsedFeed
import com.dewijones92.totum.data.rss.PodcastChaptersJson
import com.dewijones92.totum.data.rss.RssParseResult
import com.dewijones92.totum.data.rss.RssParser
import com.dewijones92.totum.data.subscription.FeedSync
import com.dewijones92.totum.data.subscription.KnownChapters
import com.dewijones92.totum.data.subscription.PublishedItem
import com.dewijones92.totum.data.subscription.SubscriptionStore
import com.dewijones92.totum.domain.Chapter
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PublisherChoice
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import com.dewijones92.totum.domain.publisherFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant

public class DefaultPodcastRepository(
    private val fetcher: HttpTextFetcher,
    private val store: SubscriptionStore,
    private val parser: RssParser = RssParser(),
    private val clock: Clock = Clock.systemUTC(),
    /** What the makers say of their episodes, each time a followed feed is read (ADR 343). */
    private val onWords: suspend (List<MakersWords>) -> Unit = {},
) : PodcastRepository {

    override fun observeSubscriptions(): Flow<List<Subscription>> = store.observeSubscriptions()

    override fun observeEpisodes(): Flow<List<MediaItem>> = store.observeItems()

    override fun observeEpisodesSince(since: Instant): Flow<List<PublishedItem>> = store.observePublishedSince(since)

    override suspend fun episodesOf(id: SourceId): List<MediaItem> = store.itemsOf(id)

    override suspend fun subscribe(feedUrl: HttpUrl): SubscribeResult {
        val id = MediaSource.PodcastFeed.idFor(feedUrl)
        if (store.contains(id)) return SubscribeResult.AlreadySubscribed(id)

        val loaded = when (val read = load(feedUrl, "subscribe")) {
            is Loaded.Feed -> read
            is Loaded.NotModified -> error("a subscribe sent no validators, so no server can answer 304")
            is Loaded.Unreachable -> return SubscribeResult.Failure.Network(read.detail)
            is Loaded.Invalid -> return SubscribeResult.Failure.InvalidFeed(read.detail)
        }
        val (source, items, sync) = loaded
        Diag.log("subs", "subscribed \"${source.title}\" (${items.size} episodes) $feedUrl")
        onWords(loaded.words)
        store.saveSource(
            subscription = Subscription(source = source, subscribedAt = clock.instant()),
            items = items,
            sync = sync,
        )
        return SubscribeResult.Subscribed(source)
    }

    override suspend fun preview(feedUrl: HttpUrl): PreviewResult =
        when (val loaded = load(feedUrl, "preview", remoteChapters = false)) {
            is Loaded.Feed -> {
                Diag.log(
                    "podcast",
                    "preview \"${loaded.source.title}\" episodes=${loaded.items.size} " +
                        "artwork=${loaded.source.artworkUrl != null} $feedUrl",
                )
                PreviewResult.Loaded(loaded.source, loaded.items)
            }
            is Loaded.NotModified -> PreviewResult.Failed("a preview sent no validators")
            is Loaded.Unreachable -> PreviewResult.Failed(loaded.detail)
            is Loaded.Invalid -> PreviewResult.Failed(loaded.detail)
        }

    private sealed interface Loaded {
        data class Feed(
            val source: MediaSource.PodcastFeed,
            val items: List<MediaItem>,
            val sync: FeedSync,
            val words: List<MakersWords>,
        ) : Loaded
        data class NotModified(val validators: FeedValidators) : Loaded
        data class Unreachable(val detail: String) : Loaded
        data class Invalid(val detail: String) : Loaded
    }

    private class ChapterTally {
        var fetched = 0
        var reused = 0
        var failed = 0
        var pastTheCap = 0
        val urls = mutableMapOf<MediaItemId, String>()

        val touched: Boolean get() = fetched + reused + failed + pastTheCap > 0
    }

    private suspend fun load(
        feedUrl: HttpUrl,
        purpose: String,
        id: SourceId = MediaSource.PodcastFeed.idFor(feedUrl),
        remoteChapters: Boolean = true,
        held: FeedSync? = null,
    ): Loaded {
        val validators = validatorsToSend(held, purpose, feedUrl)
        val (body, received) = when (val fetched = fetcher.fetchIfChanged(feedUrl, validators)) {
            is ConditionalFetch.Changed -> fetched.body to fetched.validators
            ConditionalFetch.NotModified -> return Loaded.NotModified(validators)
            is ConditionalFetch.Failed -> {
                Diag.warn("subs", "$purpose failed for $feedUrl: ${fetched.failure.detail}")
                return Loaded.Unreachable(fetched.failure.detail)
            }
        }
        val knownChapters = if (remoteChapters && held != null) store.knownChapters(id) else emptyMap()
        val tally = ChapterTally()
        return withContext(Dispatchers.Default) {
            val read = when {
                ArchiveBooks.isBook(feedUrl) -> ArchiveItemParser.parse(body)
                BbcProgrammes.isProgramme(feedUrl) -> IblEpisodesParser.parse(body)
                else -> parser.parse(body)
            }
            val parsed = when (val result = read) {
                is RssParseResult.Success -> result.feed
                is RssParseResult.Failure -> {
                    Diag.warn("subs", "$purpose: unparseable feed $feedUrl: ${result.detail}")
                    return@withContext Loaded.Invalid(result.detail)
                }
            }
            val source = parsed.toMediaSource(id, feedUrl)
            val decisions = mutableListOf<PublisherChoice>()
            val listed = parsed.episodes.mapIndexed { index, episode ->
                val chapters = if (remoteChapters) {
                    resolveChapters(episode, index, episode.itemId(source), knownChapters, tally)
                } else {
                    episode.chapters
                }
                episode.toMediaItem(source, parsed, chapters, decisions)
            }
            val items = listed.distinctBy { it.id }
            if (items.size < listed.size) {
                Diag.warn(
                    "podcast",
                    "dewidebug \"${source.title}\" ($purpose) names ${listed.size - items.size} episode(s) twice " +
                        "under one id; the first of each is kept, ${items.size} of ${listed.size}",
                )
            }
            Diag.log("podcast", parsed.namingDecision(decisions))
            if (tally.touched) {
                Diag.log(
                    "podcast",
                    "chapter files: ${tally.fetched} fetched, ${tally.reused} reused, ${tally.failed} failed, " +
                        "${tally.pastTheCap} not fetched past the newest $REMOTE_CHAPTERS_LIMIT " +
                        "[feed \"${source.title}\" $purpose]",
                )
            }
            val words = parsed.episodes.map { it.words(source) }.distinctBy { it.id }
            Loaded.Feed(source, items, FeedSync(received, PARSE_GENERATION, tally.urls), words)
        }
    }

    private fun validatorsToSend(held: FeedSync?, purpose: String, feedUrl: HttpUrl): FeedValidators {
        if (held == null || held.validators.isEmpty) return FeedValidators.NONE
        if (held.generation != PARSE_GENERATION) {
            Diag.log(
                "podcast",
                "$purpose reads $feedUrl in full: its stored reading is from an older parser " +
                    "(generation ${held.generation ?: "none"}, now $PARSE_GENERATION), " +
                    "so ${held.validators} is not sent",
            )
            return FeedValidators.NONE
        }
        return held.validators
    }

    override suspend fun unsubscribe(id: SourceId) {
        Diag.log("subs", "unsubscribed ${id.value}")
        store.removeSource(id)
    }

    override suspend fun refresh(): RefreshReport {
        val subs = store.observeSubscriptions().first()
        val updated = mutableListOf<SourceId>()
        val failures = mutableListOf<FeedRefreshFailure>()
        var notModified = 0
        var unsubscribed = 0
        subs.forEach { sub ->
            when (val outcome = refreshFeed(sub)) {
                FeedRefresh.Changed -> updated += sub.source.id
                FeedRefresh.NotModified -> {
                    updated += sub.source.id
                    notModified++
                }
                FeedRefresh.Unsubscribed -> unsubscribed++
                is FeedRefresh.Failed -> failures += outcome.failure
            }
        }
        // One line per refresh, not per feed: a summary is what a report can afford, and the
        // failures are named individually below only when there are any.
        Vitals.add("podcast.refreshes")
        Vitals.add("podcast.feedFailures", failures.size.toLong())
        Vitals.add("podcast.feedsNotModified", notModified.toLong())
        Diag.log(
            "podcast",
            "refreshed ${subs.size} feed(s): ${updated.size} updated ($notModified not modified), " +
                "${failures.size} failed, $unsubscribed unsubscribed meanwhile",
        )
        failures.forEach { failure ->
            // WHY, per feed, because the fix differs: a moved feed needs re-subscribing, a
            // malformed one is the publisher's problem, and everything failing at once is the
            // network. Warn, so it survives a filtered report.
            Diag.warn("podcast", "did not update \"${failure.title}\" — ${failure.describe()}")
        }
        if (failures.isNotEmpty() && updated.isEmpty()) {
            Diag.warn(
                "podcast",
                "EVERY feed failed (${failures.size}) — nearly always the network, not the feeds",
            )
        }
        return RefreshReport(updated, failures)
    }

    /**
     * Re-fetches one feed's episodes, returning null on success or WHY it did not update.
     *
     * A fetch/parse failure still leaves the stored episodes intact — a 404 must never wipe
     * episodes already on the device — but it is no longer silent. These were three bare
     * `return`s, so a feed that moved or started serving malformed XML just stopped updating
     * with nothing anywhere to say so.
     */
    private suspend fun refreshFeed(sub: Subscription): FeedRefresh {
        val title = sub.source.title
        val source = sub.source as? MediaSource.PodcastFeed
            ?: return FeedRefresh.Failed(FeedRefreshFailure.NotAFeed(sub.source.id, title))
        val held = store.feedSync(source.id)
        val loaded = when (val read = load(source.feedUrl, "refresh", source.id, held = held)) {
            is Loaded.Feed -> read
            is Loaded.NotModified -> {
                Diag.log(
                    "podcast",
                    "feed \"$title\" not modified (HTTP 304 to ${read.validators}), nothing new: ${source.feedUrl}",
                )
                return FeedRefresh.NotModified
            }
            is Loaded.Unreachable ->
                return FeedRefresh.Failed(FeedRefreshFailure.Unreachable(source.id, title, read.detail))
            is Loaded.Invalid ->
                return FeedRefresh.Failed(FeedRefreshFailure.Unparseable(source.id, title, read.detail))
        }
        val (refreshed, items, sync) = loaded
        // Before the feed is noted as read: a refresh that breaks off in between reads it in full again.
        onWords(loaded.words)
        val saved = store.saveIfSubscribed(
            // The source is rebuilt from THIS parse, not carried over from storage. It used to be
            // the stored one, so a refresh could never teach an existing subscription anything the
            // feed had started saying — which is how the publisher landed on every episode row and
            // on none of the feeds: `toMediaSource` was only ever reached by `subscribe`. Found by
            // reading `podcast_feeds` after a refresh rather than by reading the code.
            //
            // A feed that renames itself now takes its new name here too, which is a change and the
            // right one: the old behaviour kept the name from the day you subscribed for ever.
            // Keeps the original subscribedAt, so refreshing still doesn't reorder feeds.
            subscription = Subscription(source = refreshed, subscribedAt = sub.subscribedAt),
            items = items,
            sync = sync,
        )
        if (saved) return FeedRefresh.Changed
        Diag.log("podcast", "dewidebug \"$title\" was unsubscribed while it refreshed, so its ${items.size} item(s) go")
        return FeedRefresh.Unsubscribed
    }

    private sealed interface FeedRefresh {
        data object Changed : FeedRefresh
        data object NotModified : FeedRefresh
        data object Unsubscribed : FeedRefresh
        data class Failed(val failure: FeedRefreshFailure) : FeedRefresh
    }

    /**
     * Chapters for an episode: inline Podlove chapters if present, else the
     * Podcasting 2.0 remote chapters JSON — fetched only for the newest episodes
     * (a feed can link one per episode) and fail-open, like SponsorBlock.
     *
     * A chapter file already read from the same address is reused rather than fetched again, so a
     * refresh fetches only for a new episode or one whose feed now names another file; one that
     * failed is not recorded, so it is tried again. The cap counts fetches: an episode pushed past
     * it by a newer one keeps the chapters it had.
     */
    private suspend fun resolveChapters(
        episode: ParsedEpisode,
        index: Int,
        itemId: MediaItemId,
        known: Map<MediaItemId, KnownChapters>,
        tally: ChapterTally,
    ): List<Chapter> {
        if (episode.chapters.isNotEmpty()) return episode.chapters
        val address = episode.chaptersUrl ?: return emptyList()
        val before = known[itemId]
        if (before != null && before.url == address) {
            tally.reused++
            tally.urls[itemId] = address
            return before.chapters
        }
        if (index >= REMOTE_CHAPTERS_LIMIT) {
            tally.pastTheCap++
            return emptyList()
        }
        val url = HttpUrl.parse(address) ?: return emptyList()
        val body = (fetcher.fetch(url) as? FetchResult.Success)?.body
        if (body == null) {
            tally.failed++
            return emptyList()
        }
        tally.fetched++
        tally.urls[itemId] = address
        return PodcastChaptersJson.parse(body)
    }

    /**
     * The show's name ALWAYS wins the maker line, and the publisher gets its own.
     *
     * This read `author ?: feedTitle` — the episode's `itunes:author` beating the show — so any
     * feed that names its network showed "Gatehanger" and never "The Rest Is Potatoes", in every
     * list, the queue, the player and the notification. Both are facts and neither substitutes for
     * the other, so both are carried and [MediaItem.publisher] is the second one.
     *
     * A publisher equal to the show name is dropped rather than repeated: most feeds set
     * `itunes:author` to the show's own title, and two identical lines say less than one.
     */
    private fun ParsedEpisode.toMediaItem(
        source: MediaSource.PodcastFeed,
        feed: ParsedFeed,
        chapters: List<Chapter>,
        /**
         * Where this episode's publisher decision is RECORDED as it is taken, so the log describes
         * the choices actually stored rather than a second evaluation of the same inputs. The line
         * re-derived them, which is the sin its own KDoc is about, one level up.
         *
         * Deliberately NOT defaulted. A default would let a third call site quietly collect its
         * decisions into a throwaway list, and the failure would be a silently wrong `episodes=N`
         * in a report — the shape of bug this whole parameter exists to prevent. Without one it is
         * a compile error.
         */
        decisions: MutableList<PublisherChoice>,
    ) = MediaItem(
        // Stable per feed: guid, else enclosure, else its title and date — in that order of trust.
        id = itemId(source),
        sourceId = source.id,
        title = title,
        publishedAt = publishedAt,
        duration = duration,
        author = feed.title,
        publisher = publisherFor(author, feed.author, feed.title).also { decisions += it }.nameOrNull,
        description = description,
        thumbnailUrl = imageUrl?.let(HttpUrl::parse) ?: source.artworkUrl,
        mediaUrl = enclosureUrl?.let(HttpUrl::parse),
        chapters = chapters,
        availableUntil = availableUntil,
        contentKind = MediaContentKind.AUDIOBOOK.takeIf { ArchiveBooks.isBook(source.feedUrl) }
            ?: MediaContentKind.STANDARD,
    )

    internal companion object {
        /** Cap on remote-chapter fetches per feed refresh, so a fully-chaptered feed can't fan out. */
        const val REMOTE_CHAPTERS_LIMIT = 30

        /** Feeds are read in full once more when the reading changes, and the rules for labels are part of it. */
        const val PARSE_GENERATION = 1 + LabelJudge.RULES
    }
}

/**
 * What this feed called itself, what it called its publisher, and what became of the second name
 * — counted from the decisions the mapping ACTUALLY TOOK, handed in rather than re-derived.
 *
 * It re-derived them from `episodes` until an adversarial review pointed out that this is the
 * same sin the paragraph below is about, one level up: identical inputs today, but a description
 * of a second evaluation rather than of what was stored. The distinct count is back for the same
 * reason — `shown=273` alone cannot tell one network across 273 episodes from 273 guest authors.
 *
 * The first version of this line inferred the reason from the channel-level author alone, and so
 * said "the feed named no publisher" about a feed that named one on every episode and had it
 * dropped as a repeat of the show — the opposite of the truth, in the commonest case the line
 * was written for. Every decision is now taken by [publisherFor] and tallied here, so what the
 * report says is what actually happened.
 *
 * One line per feed load: a subscribe, a refresh, or a preview (one per podcast page opened). Feeds
 * refresh on the order of hours and pages open on a tap, so this cannot crowd the bounded report buffer.
 */
private fun ParsedFeed.namingDecision(decisions: List<PublisherChoice>): String {
    val named = decisions.filterIsInstance<PublisherChoice.Named>()
    val repeats = decisions.filterIsInstance<PublisherChoice.RepeatsShow>()
    val silent = decisions.count { it is PublisherChoice.NotGiven }
    // Case-folded: `publisherFor` trims the ends but compares case-insensitively only against
    // the SHOW, never among publishers — so a feed spelling its network "Gatehanger" on some
    // episodes and "gatehanger" on others reported "(2 distinct)" where a person reads one.
    val distinct = named.map { it.name }.distinctBy { it.lowercase() }
    val example = (distinct.firstOrNull() ?: repeats.firstOrNull()?.name)
        ?.let { " e.g. \"$it\"" }.orEmpty()
    return "names show=\"$title\" channelAuthor=${author?.trim()?.ifEmpty { null } ?: "none"} " +
        "episodes=${decisions.size} shown=${named.size} (${distinct.size} distinct) " +
        "droppedAsRepeatOfTheShow=${repeats.size} named-nobody=$silent$example"
}

private fun ParsedEpisode.itemId(source: MediaSource.PodcastFeed) = MediaItemId(
    guid ?: enclosureUrl ?: "${source.feedUrl.value}#$title${publishedAt?.let { "@$it" }.orEmpty()}"
)

private fun ParsedEpisode.words(source: MediaSource.PodcastFeed) = MakersWords(
    id = itemId(source),
    title = title,
    description = description,
    maker = source.title,
    people = people,
    isTrailer = isTrailer,
)

private fun ParsedFeed.toMediaSource(id: SourceId, feedUrl: HttpUrl) = MediaSource.PodcastFeed(
    id = id,
    title = title,
    feedUrl = feedUrl,
    websiteUrl = websiteUrl?.let(HttpUrl::parse),
    // The channel-level author only. An episode's own is a fact about that episode, not about
    // the show, and the same rule drops it when it merely repeats the title.
    publisher = publisherFor(episodeAuthor = null, feedAuthor = author, show = title).nameOrNull,
    artworkUrl = imageUrl?.let(HttpUrl::parse),
)
