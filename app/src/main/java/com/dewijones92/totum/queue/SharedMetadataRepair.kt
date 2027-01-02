package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.youTubeThumbnailUrl
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.history.PlayHistoryStore
import com.dewijones92.totum.data.playlist.LocalPlaylistStore
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.torrent.HomeTorrentServer
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.TorrentIds
import com.dewijones92.totum.domain.hasPlaceholderTitle
import com.dewijones92.totum.domain.titleIsKnown
import com.dewijones92.totum.domain.wantsALength
import com.dewijones92.totum.domain.withLength
import com.dewijones92.totum.durations.LengthBackfill
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.innertube.related.YouTubeRelated
import com.dewijones92.totum.jobs.LastRuns
import com.dewijones92.totum.settings.NetworkStatus
import com.dewijones92.totum.video.VideoPlaybackLauncher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlin.math.pow
import kotlin.random.Random
import kotlin.time.Duration

internal class SavedRows(
    private val playlists: LocalPlaylistStore,
    private val history: PlayHistoryStore,
    private val runs: LastRuns,
    private val metered: () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {

    fun whyNotNow(): String? {
        val sinceLastMs = runs.get(SAVED_JOB)?.let { now() - it.ranAtMs }
        return when {
            sinceLastMs != null && sinceLastMs in 0 until SAVED_EVERY_MS ->
                "asked ${sinceLastMs / MS_PER_MINUTE} min ago"
            metered() -> "the connection is metered"
            else -> null
        }
    }

    fun asking(detail: String) = runs.succeeded(SAVED_JOB, detail)

    fun mayGoOn(): Boolean = !metered().also { onMobileData ->
        if (onMobileData) Diag.log("metadata", "saved rows: stopped part-way, the connection is metered now")
    }

    suspend fun all(): List<PlayableItem> = history.observe().first() +
        playlists.observePlaylists().first().flatMap { playlists.observeItems(it.id).first() }

    suspend fun learnFacts(resolved: MediaItem) {
        playlists.learnFacts(resolved)
        history.learnFacts(resolved)
    }
}

internal data class HeldItems(val all: List<PlayableItem>, val running: List<PlayableItem>)

internal fun repairCandidates(snapshot: QueueSnapshot, held: HeldItems): List<PlayableItem> {
    val wanted = Wanted()
    val near = snapshot.place.let { it + NEAR.first..it + NEAR.last }
    snapshot.entries.forEachIndexed { i, entry -> wanted.add(entry.item, listed = i in near, length = i in near) }
    held.all.forEach { wanted.add(it, listed = true, length = false) }
    held.running.forEach { if (it.needsALength) wanted.lengths += it }
    return wanted.inOrder()
}

private class Wanted {
    private val titles = ArrayList<PlayableItem>()
    private val dates = ArrayList<PlayableItem>()
    private val views = ArrayList<PlayableItem>()
    private val artists = ArrayList<PlayableItem>()
    private val posters = ArrayList<PlayableItem>()
    val lengths = ArrayList<PlayableItem>()

    fun add(item: PlayableItem, listed: Boolean, length: Boolean) {
        if (item.needsATitle) titles += item
        if (item.needsAnArtist) artists += item
        if (item.needsAPoster) posters += item
        if (listed && item.needsADate) dates += item
        if (listed && item.needsViews) views += item
        if (length && item.needsALength) lengths += item
    }

    fun inOrder(): List<PlayableItem> =
        (titles + dates + views + artists + posters + lengths).distinctBy { it.item.id }
}

internal class SharedMetadataRepair(
    private val queue: StateFlow<QueueSnapshot>,
    private val downloads: DownloadManager,
    private val resolve: suspend (PlayableItem) -> MediaItem?,
    private val onResolved: (MediaItem) -> Unit,
    private val awaitNetwork: suspend () -> Unit,
    private val scope: CoroutineScope,
    private val retryDelayMs: Long = 30_000,
    private val now: () -> Long = System::currentTimeMillis,
    private val factsOf: suspend (MediaItemId) -> WatchFacts? = { null },
    private val onWords: suspend (MediaItem) -> Unit = {},
    private val artistOf: suspend (PlayableItem) -> String? = { null },
    private val posterOf: suspend (PlayableItem) -> HttpUrl? = { null },
    private val lengthOf: suspend (PlayableItem) -> Duration? = { null },
    private val io: CoroutineContext = Dispatchers.IO,
    private val batchSize: Int = BATCH_SIZE,
    private val batchGapMs: Long = BATCH_GAP_MS,
    private val saved: SavedRows? = null,
    private val random: Random = Random.Default,
) {
    private class Tries(val count: Int, val nextAt: Long)

    // The queue's collector and the saved rows both use this map: safe only while both stay on the main thread.
    private val tries = HashMap<MediaItemId, Tries>()

    private val changes = AtomicInteger()
    private val scans = AtomicInteger()

    fun start() {
        scope.launch {
            combine(queue, downloads.observeRecords().map { heldItems(it) }.distinctUntilChanged()) { snapshot, held ->
                scans.incrementAndGet()
                repairCandidates(snapshot, held)
            }.distinctUntilChanged().flowOn(io).collectLatest { candidates -> repairAll(candidates) }
        }
        saved?.let { rows -> scope.launch { repairSaved(rows) } }
    }

    private suspend fun repairSaved(rows: SavedRows) {
        delay(SAVED_WAIT_MS)
        rows.whyNotNow()?.let { return Diag.log("metadata", "saved rows: not asked this time, $it") }
        val lacking = off { rows.all() }
            .filter { it.need == Need.TITLE || it.need == Need.DATE || it.need == Need.VIEWS }
            .distinctBy { it.item.id }
        val asked = lacking.shuffled(random).take(SAVED_A_RUN)
        rows.asking(
            "${lacking.size} starred, playlist and History row(s) lack views or a date, asking about ${asked.size}",
        )
        if (asked.isNotEmpty()) repairAll(asked, rows::mayGoOn)
    }

    private fun heldItems(records: List<DownloadRecord>): HeldItems {
        val seen = changes.incrementAndGet()
        if (seen % CHANGES_PER_LOG == 0) {
            Diag.log("metadata", "$seen download change(s) seen, the queue scanned ${scans.get()} time(s)")
        }
        return HeldItems(
            all = records.map { it.item },
            running = records.filter { it.state is DownloadState.Downloading }.map { it.item },
        )
    }

    private suspend fun repairAll(candidates: List<PlayableItem>, mayGoOn: () -> Boolean = { true }) {
        val repaired = HashSet<MediaItemId>()
        while (true) {
            val left = candidates.filter { it.item.id !in repaired && (tries[it.item.id]?.count ?: 0) < it.maxTries }
            if (left.isEmpty()) return
            val due = left.filter { (tries[it.item.id]?.nextAt ?: 0) <= now() }
            if (due.isEmpty()) {
                delay(left.minOf { tries.getValue(it.item.id).nextAt } - now())
                continue
            }
            if (!runPass(due, candidates.size, repaired, mayGoOn)) return
        }
    }

    private suspend fun runPass(
        due: List<PlayableItem>,
        candidates: Int,
        repaired: MutableSet<MediaItemId>,
        mayGoOn: () -> Boolean,
    ): Boolean {
        val tally = PassTally(due.size, candidates)
        val posters = HashMap<String, Result<HttpUrl?>>()
        val started = now()
        var finished = false
        try {
            due.chunked(batchSize).forEachIndexed { index, batch ->
                if (index > 0) delay(batchGapMs)
                awaitNetwork()
                batch.forEach { item ->
                    if (!mayGoOn()) return false
                    if (repair(item, posters, tally)) {
                        repaired += item.item.id
                        tries.remove(item.item.id)
                    } else {
                        failed(item, tally)
                    }
                }
                tally.batches++
            }
            finished = true
            return true
        } finally {
            Diag.log("metadata", tally.summary(finished, now() - started, batchSize, batchGapMs))
        }
    }

    private fun failed(item: PlayableItem, tally: PassTally) {
        val id = item.item.id
        val count = (tries[id]?.count ?: 0) + 1
        val gap = retryDelayMs * BACK_OFF.pow(count - 1).toLong()
        tries[id] = Tries(count, now() + gap)
        tally.askedAgain(giveUp = count >= item.maxTries, gapMs = gap)
    }

    private suspend fun <T> off(block: suspend () -> T): T = withContext(io) { block() }

    private suspend fun learnWatchFacts(item: PlayableItem, tally: PassTally): MediaItem? {
        val facts = off { factsOf(item.item.id) } ?: return null
        val row = item.item
        facts.description?.let { onWords(row.copy(description = it)) }
        val learned = row.learning(facts)
        tally.watchPage(
            gaveDate = learned.publishedAt != row.publishedAt,
            gaveViews = learned.viewsText != row.viewsText,
        )
        return learned.takeIf { it != row }
    }

    private suspend fun learnLength(item: PlayableItem): MediaItem? =
        lengthOf(item)?.let { item.item.withLength(it) }

    private suspend fun learnArtist(item: PlayableItem): MediaItem? {
        val artist = off { artistOf(item) } ?: return null
        return item.item.copy(author = artist)
    }

    private suspend fun learnPoster(
        item: PlayableItem,
        posters: MutableMap<String, Result<HttpUrl?>>,
        tally: PassTally,
    ): MediaItem? {
        val torrentName = item.item.author.orEmpty()
        val known = posters[torrentName]
        val answer = if (known != null) {
            tally.posterReused++
            known
        } else {
            tally.posterLookups++
            lookUpPoster(item).also { posters[torrentName] = it }
        }
        val poster = answer.getOrThrow() ?: return null
        return item.item.copy(thumbnailUrl = poster)
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun lookUpPoster(item: PlayableItem): Result<HttpUrl?> = try {
        Result.success(off { posterOf(item) })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    private suspend fun learnTitle(item: PlayableItem, tally: PassTally): MediaItem? {
        val fromResolve = off { resolve(item) }
            ?.takeIf { it.id == item.item.id && it.titleIsKnown }
        if (fromResolve != null) return fromResolve
        return learnWatchFacts(item, tally)?.takeIf { it.titleIsKnown }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun repair(
        item: PlayableItem,
        posters: MutableMap<String, Result<HttpUrl?>>,
        tally: PassTally,
    ): Boolean {
        return try {
            val resolved = when (item.need) {
                Need.TITLE -> learnTitle(item, tally)
                Need.ARTIST -> learnArtist(item)
                Need.POSTER -> learnPoster(item, posters, tally)
                Need.DATE, Need.VIEWS -> learnWatchFacts(item, tally)
                Need.LENGTH -> learnLength(item)
            }
            currentCoroutineContext().ensureActive()
            if (resolved == null) {
                tally.none(item.need)
                false
            } else {
                downloads.learnFacts(resolved)
                saved?.learnFacts(resolved)
                onResolved(resolved)
                tally.learned(item.need, resolved)
                true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (tally.failed(item.need, failure)) {
                Diag.warn(
                    "metadata",
                    "${item.item.id.value}: metadata repair failed; the first of its pass, the rest are counted",
                    failure,
                )
            }
            false
        }
    }
}

private class PassTally(private val due: Int, private val candidates: Int) {
    private val repaired = EnumMap<Need, Int>(Need::class.java)
    private val nothing = EnumMap<Need, Int>(Need::class.java)
    private val broken = EnumMap<Need, Int>(Need::class.java)
    private val reasons = LinkedHashMap<String, Int>()
    private val examples = ArrayList<String>()
    private var gaveUp = 0
    private var retrying = 0
    private var nextRetryMs: Long? = null

    var posterLookups = 0
    var posterReused = 0
    var batches = 0
    private var watchPageDates = 0
    private var watchPageViews = 0

    fun watchPage(gaveDate: Boolean, gaveViews: Boolean) {
        if (gaveDate) watchPageDates++
        if (gaveViews) watchPageViews++
    }

    fun learned(need: Need, resolved: MediaItem) {
        repaired.merge(need, 1, Int::plus)
        if (examples.size < EXAMPLES) {
            examples += "${resolved.id.value} learned ${need.label}"
        }
    }

    fun none(need: Need) {
        nothing.merge(need, 1, Int::plus)
    }

    fun failed(need: Need, failure: Exception): Boolean {
        broken.merge(need, 1, Int::plus)
        val first = reasons.isEmpty()
        reasons.merge(failure.javaClass.simpleName, 1, Int::plus)
        return first
    }

    fun askedAgain(giveUp: Boolean, gapMs: Long) {
        if (giveUp) {
            gaveUp++
        } else {
            retrying++
            nextRetryMs = minOf(nextRetryMs ?: gapMs, gapMs)
        }
    }

    fun summary(finished: Boolean, tookMs: Long, batchSize: Int, batchGapMs: Long): String {
        val byNeed = Need.entries.mapNotNull { need ->
            val r = repaired[need] ?: 0
            val n = nothing[need] ?: 0
            val f = broken[need] ?: 0
            if (r + n + f == 0) null else "${need.label} repaired $r none $n failed $f"
        }
        return buildString {
            append("pass: due=$due of $candidates candidate(s) repaired=${repaired.values.sum()} ")
            append("none=${nothing.values.sum()} failed=${broken.values.sum()} ")
            append("[${byNeed.joinToString("; ")}] ")
            append("poster lookups=$posterLookups reused=$posterReused ")
            append("watch page gave dates=$watchPageDates views=$watchPageViews ")
            append("gave up=$gaveUp retrying=$retrying")
            nextRetryMs?.let { append(" (next in ${it}ms)") }
            append(" reasons=$reasons ")
            append("batches=$batches of $batchSize every ${batchGapMs}ms in ${tookMs}ms")
            if (!finished) append(" INTERRUPTED before every row was tried")
            if (examples.isNotEmpty()) append("; first: ${examples.joinToString(", ")}")
        }
    }

    private companion object {
        const val EXAMPLES = 3
    }
}

internal class MetadataLookups(
    val launcher: VideoPlaybackLauncher,
    val related: YouTubeRelated,
    val music: YouTubeMusicCatalogue,
    val lengths: LengthBackfill,
    val learnWords: suspend (MediaItem, String) -> Unit,
    val torrents: () -> HomeTorrentServer? = { null },
)

internal fun CoroutineScope.startSharedMetadataRepair(
    queue: PlaybackQueue,
    downloads: DownloadManager,
    network: NetworkStatus,
    lookups: MetadataLookups,
    saved: SavedRows,
) {
    SharedMetadataRepair(
        queue = queue.state,
        downloads = downloads,
        resolve = { item ->
            val watchUrl = (item.handle as? PlayHandle.Video)?.watchUrl ?: item.item.mediaUrl
            watchUrl?.takeIf { it.youTubeVideoId() != null }?.let { url ->
                lookups.launcher.describe(url, item.item.sourceId)?.let { described ->
                    if (described.thumbnailUrl != null) {
                        described
                    } else {
                        described.copy(thumbnailUrl = url.youTubeVideoId()?.let(::youTubeThumbnailUrl))
                    }
                }
            }
        },
        onResolved = { resolved ->
            queue.adoptFacts(resolved)
            launch { lookups.learnWords(resolved, "a resolved video") }
        },
        awaitNetwork = network::awaitOnline,
        scope = this,
        factsOf = lookups.related::watchFactsOf,
        onWords = { lookups.learnWords(it, "a watch page") },
        artistOf = ArtistLookup(lookups.music)::of,
        posterOf = { item -> item.item.author?.let { lookups.torrents()?.posterFor(it) } },
        lengthOf = { item -> lookups.lengths.lengthOf(item.item) },
        saved = saved,
    ).start()
}

internal val MediaItem.saysNoDate: Boolean
    get() = publishedAt == null && publishedText == null && contentKind != MediaContentKind.MUSIC

internal val PlayableItem.needsATitle: Boolean
    get() = item.hasPlaceholderTitle && (handle is PlayHandle.Video || item.mediaUrl?.youTubeVideoId() != null)

internal val PlayableItem.needsADate: Boolean
    get() = handle is PlayHandle.Video && item.saysNoDate && !item.hasPlaceholderTitle

internal val PlayableItem.saysNoViews: Boolean
    get() = handle is PlayHandle.Video && item.viewsText == null && !item.hasPlaceholderTitle

internal val PlayableItem.needsViews: Boolean
    get() = saysNoViews

private val MediaItem.saysNoArtist: Boolean
    get() = author == null && (contentKind == MediaContentKind.MUSIC || sourceId.value.startsWith("music:"))

internal val PlayableItem.needsAnArtist: Boolean
    get() = item.saysNoArtist && !item.hasPlaceholderTitle

internal val PlayableItem.needsAPoster: Boolean
    get() = item.sourceId == TorrentIds.SOURCE && item.contentKind != MediaContentKind.AUDIOBOOK &&
        item.thumbnailUrl == null && !item.author.isNullOrBlank()

private enum class Need(val label: String) {
    TITLE("title"),
    DATE("date"),
    VIEWS("views"),
    ARTIST("artist"),
    POSTER("poster"),
    LENGTH("length"),
}

internal val PlayableItem.needsALength: Boolean
    get() = handle is PlayHandle.Video && item.wantsALength && !item.hasPlaceholderTitle

private val PlayableItem.need: Need
    get() = when {
        item.hasPlaceholderTitle -> Need.TITLE
        needsAnArtist -> Need.ARTIST
        needsAPoster -> Need.POSTER
        needsADate -> Need.DATE
        needsViews -> Need.VIEWS
        else -> Need.LENGTH
    }

private val PlayableItem.maxTries: Int get() = if (need == Need.TITLE) MAX_TRIES else DATE_TRIES

internal val NEAR = -5..30
private const val SAVED_WAIT_MS = 60_000L
private const val SAVED_A_RUN = 20
private const val SAVED_JOB = "saved-rows"
private const val MS_PER_MINUTE = 60_000L
private const val SAVED_EVERY_MS = 24 * 60 * MS_PER_MINUTE
private const val MAX_TRIES = 5
private const val DATE_TRIES = 2
private const val BACK_OFF = 4.0
private const val BATCH_SIZE = 20
private const val BATCH_GAP_MS = 1_000L
private const val CHANGES_PER_LOG = 1_000
