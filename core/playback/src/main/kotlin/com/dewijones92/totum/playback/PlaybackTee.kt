package com.dewijones92.totum.playback

import android.os.StatFs
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.safeCopy
import com.dewijones92.totum.domain.ByteRange
import com.dewijones92.totum.domain.PlayerSpot
import com.dewijones92.totum.domain.STREAM_COPY_SUFFIX
import com.dewijones92.totum.domain.StreamTee
import com.dewijones92.totum.domain.StreamTeeFiller
import com.dewijones92.totum.domain.StreamTeePlan
import com.dewijones92.totum.domain.TeeOutcome
import com.dewijones92.totum.domain.TeeProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Suppress("TooManyFunctions")
@OptIn(markerClass = [UnstableApi::class])
public object PlaybackTee : StreamTee {

    private data class Offer(val key: String, val url: String, val length: Long, val itag: String)

    private data class Refusal(val key: String, val why: String)

    private val owners = StreamOwners()
    private val offers = ConcurrentHashMap<String, Offer>()
    private val teeable = MutableStateFlow<Set<String>>(emptySet())
    private val networkBytes = ConcurrentHashMap<String, AtomicLong>()

    private val refusals = ConcurrentHashMap<String, Refusal>()

    @Volatile private var unowned: String? = null

    @Volatile private var wantedLanguages: () -> List<String> = { emptyList() }

    @Volatile private var spotOf: (String) -> PlayerSpot? = { null }

    @Volatile private var cacheOf: (() -> Cache)? = null

    @Volatile private var sourceOf: (() -> CacheDataSource)? = null

    public val teeableNow: StateFlow<Set<String>> = teeable.asStateFlow()

    public fun attach(languages: () -> List<String> = { emptyList() }, spot: (String) -> PlayerSpot?) {
        wantedLanguages = languages
        spotOf = spot
    }

    internal fun install(store: () -> Cache, fillSource: () -> CacheDataSource) {
        cacheOf = store
        sourceOf = fillSource
    }

    public fun networkBytesFor(itemId: String): Long =
        offers[itemId]?.let { networkBytes[it.key]?.get() } ?: 0L

    internal fun handed(itemId: String, vararg urls: String?) {
        urls.forEach { url ->
            val before = owners.handed(itemId, url) ?: return@forEach
            Diag.log("tee", "dewidebug $itemId: plays the same stream that was handed to the player for $before")
        }
    }

    internal fun noteOpen(url: String) {
        val key = StreamOwners.youTubeKey(url) ?: return
        if (url.substringAfter('?', "").split('&').none { it.startsWith("mime=audio") }) return
        val parts = key.split(':')
        val streamId = parts.getOrNull(ID_PART).orEmpty().take(STREAM_ID_CHARS)
        val itag = parts.getOrNull(ITAG_PART) ?: return
        val length = parts.getOrNull(LENGTH_PART)?.toLongOrNull()?.takeIf { it > 0 } ?: return
        val id = owners.ownerOf(key) ?: return sayUnowned(key, "stream $streamId, itag $itag, $length bytes")
        val sound = OfferedSound(itag, length, xtags = parts.drop(XTAGS_PART).joinToString(":"))
        DownloadWorth.refusal(sound, wantedLanguages(), PlaybackCache.LONGEST_COPIED_BYTES)?.let { why ->
            return refuse(id, key, why, "stream $streamId, itag $itag, $length bytes")
        }
        refusals.remove(id)
        val earlier = offers.put(id, Offer(key, url, length, itag))
        if (earlier?.key != key) {
            tellTeeable()
            Diag.log(
                "tee",
                "dewidebug $id: its audio (itag $itag, $length bytes) streams through the playback cache, " +
                    "so its download can be made from those bytes instead of fetching them again " +
                    "[matched because the player was handed this exact stream, $streamId, for it" +
                    "${earlier?.let { "; it replaces itag ${it.itag}, ${it.length} bytes" }.orEmpty()}]",
            )
        }
    }

    /** Streams open and end on several threads, so the last one to change something also tells it last. */
    @Synchronized
    private fun tellTeeable() {
        teeable.value = offers.keys.safeCopy().toSet()
    }

    private fun refuse(id: String, key: String, why: String, what: String) {
        if (offers.remove(id) != null) tellTeeable()
        if (refusals.put(id, Refusal(key, why))?.key == key) return
        Diag.log(
            "tee",
            "dewidebug $id: its download is not made from the sound that plays, because $why ($what); " +
                "it is downloaded on its own",
        )
    }

    private fun sayUnowned(key: String, what: String) {
        if (unowned == key) return
        unowned = key
        Diag.log(
            "tee",
            "dewidebug an audio stream opened that the player was not handed for any item it remembers ($what), " +
                "so no download is made from it",
        )
    }

    public fun whyNotTeeable(itemId: String): String =
        refusals[itemId]?.let { "the sound that plays is not one a download may be made from: ${it.why}" }
            ?: TeeVerdict.why(PlayRoutes.of(itemId), offers.containsKey(itemId))

    override fun canTee(itemId: String): Boolean = offers.containsKey(itemId)

    override suspend fun complete(
        itemId: String,
        target: File,
        mayFetch: () -> Boolean,
        progress: TeeProgress,
    ): TeeOutcome = withContext(Dispatchers.IO) { completeNow(itemId, target, mayFetch, progress) }

    private suspend fun completeNow(
        itemId: String,
        target: File,
        mayFetch: () -> Boolean,
        progress: TeeProgress,
    ): TeeOutcome {
        val offer = offers[itemId] ?: return TeeOutcome.Failed("no audio stream of $itemId has been opened")
        val store = cacheOf?.invoke() ?: return TeeOutcome.Failed("the playback cache is not open")
        val source = sourceOf ?: return TeeOutcome.Failed("no cache source is installed")
        noRoomFor(offer, store, target)?.let { return TeeOutcome.Failed(it) }
        val buffer = ByteArray(BUFFER_BYTES)
        val fetchedHere = AtomicLong()
        val counter = networkListener { _, bytes -> fetchedHere.addAndGet(bytes) }
        val told = CopyProgress(offer.length) { held, behindThePlayer ->
            progress.held(held, offer.length, behindThePlayer)
        }
        val say = { line: String -> Diag.log("tee", "dewidebug $itemId: $line") }
        val waiting = WaitBehindThePlayer(
            length = offer.length,
            heldBytes = { heldBytes(store, offer.key) },
            spot = { spotOf(itemId) },
            progress = told::held,
            log = say,
        )
        val watch = StandstillWatch(STANDSTILL_MS, STANDSTILL_CHECK_MS, waiting::still) {
            spotOf(itemId)?.playing == true
        }
        val filler = StreamTeeFiller(
            plan = StreamTeePlan(offer.length),
            held = { heldRanges(store, offer.key) },
            spot = { spotOf(itemId) },
            fetch = { range ->
                fetchWatched(source().also { it.addTransferListener(counter) }, offer, range, buffer, watch)
                waiting.movedOn()
            },
            wait = { delay(WAIT_MS) },
            mayFetch = mayFetch,
            log = say,
            progress = told::held,
        )
        val paused = { TeeOutcome.NotOnThisNetwork(heldBytes(store, offer.key), offer.length) }
        return try {
            when (filler.run().end) {
                StreamTeeFiller.End.WHOLE -> {
                    copyOut(source(), offer, target)
                    TeeOutcome.Completed(offer.length, fetchedHere.get(), networkBytes[offer.key]?.get() ?: UNKNOWN)
                }
                StreamTeeFiller.End.NETWORK_NOT_ALLOWED -> paused()
                StreamTeeFiller.End.PARTS_KEPT_VANISHING ->
                    throw IOException("the cache kept dropping parts of the stream while it was filled")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (!mayFetch()) return paused()
            offers.remove(itemId)
            tellTeeable()
            TeeOutcome.Failed("${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun heldRanges(store: Cache, key: String): List<ByteRange> =
        store.getCachedSpans(key).filter { it.isCached }.map { ByteRange(it.position, it.position + it.length) }

    private fun heldBytes(store: Cache, key: String): Long = heldRanges(store, key).sumOf { it.length }

    private fun noRoomFor(offer: Offer, store: Cache, target: File): String? {
        val folder = target.absoluteFile.parentFile?.apply { mkdirs() }
        val free = folder?.let { runCatching { StatFs(it.path).availableBytes }.getOrNull() } ?: 0L
        return DownloadWorth.roomRefusal(offer.length, heldBytes(store, offer.key), free)
    }

    private suspend fun fetchWatched(
        source: CacheDataSource,
        offer: Offer,
        range: ByteRange,
        buffer: ByteArray,
        watch: StandstillWatch,
    ) {
        val moved = AtomicLong()
        watch.run(moved::get) { runInterruptible { fetchRange(source, offer, range, buffer, moved) } }
            ?: throw IOException(
                "nothing moved for ${STANDSTILL_MS}ms while it is not playing: the player still holds " +
                    "the rest of the stream open",
            )
    }

    private fun fetchRange(
        source: CacheDataSource,
        offer: Offer,
        range: ByteRange,
        buffer: ByteArray,
        moved: AtomicLong,
    ) {
        val spec = DataSpec.Builder().setUri(offer.url.toUri()).setKey(offer.key)
            .setPosition(range.start).setLength(range.length).build()
        CacheWriter(source, spec, buffer) { _, _, newBytes -> moved.addAndGet(newBytes) }.cache()
    }

    private fun copyOut(source: CacheDataSource, offer: Offer, target: File) {
        val spec = DataSpec.Builder().setUri(offer.url.toUri()).setKey(offer.key)
            .setPosition(0).setLength(offer.length).build()
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + STREAM_COPY_SUFFIX)
        try {
            DataSourceInputStream(source, spec).use { input -> temp.outputStream().use { input.copyTo(it) } }
        } catch (e: IOException) {
            temp.delete()
            throw e
        }
        if (temp.length() != offer.length) {
            val got = temp.length()
            temp.delete()
            throw IOException("the copy is $got bytes, the stream is ${offer.length}")
        }
        target.delete()
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }

    internal fun countingListener(keyOf: (DataSpec) -> String?): TransferListener = networkListener { spec, bytes ->
        keyOf(spec)?.let { networkBytes.getOrPut(it) { AtomicLong() }.addAndGet(bytes) }
    }

    private fun networkListener(add: (DataSpec, Long) -> Unit): TransferListener = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

        override fun onBytesTransferred(
            source: DataSource,
            dataSpec: DataSpec,
            isNetwork: Boolean,
            bytesTransferred: Int,
        ) {
            if (isNetwork) add(dataSpec, bytesTransferred.toLong())
        }

        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    }

    private const val ID_PART = 1
    private const val ITAG_PART = 2
    private const val LENGTH_PART = 3
    private const val XTAGS_PART = 4
    private const val STREAM_ID_CHARS = 12
    private const val BUFFER_BYTES = 64 * 1024
    private const val WAIT_MS = 2_000L
    private const val STANDSTILL_MS = 15_000L
    private const val STANDSTILL_CHECK_MS = 1_000L
    private const val UNKNOWN = -1L
}
