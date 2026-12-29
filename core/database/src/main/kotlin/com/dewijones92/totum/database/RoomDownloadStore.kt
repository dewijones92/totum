package com.dewijones92.totum.database

import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.download.DownloadRequest
import com.dewijones92.totum.data.download.DownloadStore
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SkipSegment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds

/** Room-backed [DownloadStore]; the only place download entities and domain state meet. */
// The count is DownloadStore's surface plus the small entity<->domain mappers; this is the one
// place those two meet, and scattering them would defeat the point of the class.
@Suppress("TooManyFunctions")
public class RoomDownloadStore(
    private val dao: DownloadDao,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val clock: () -> Instant = Instant::now,
) : DownloadStore {

    override suspend fun learnFacts(resolved: MediaItem): Unit = dao.learnFacts(resolved)

    private val table = SharedDownloadRows(dao, scope)

    override fun observeAll(): Flow<Map<MediaItemId, DownloadState>> =
        table.observe().map { rows -> rows.associate { MediaItemId(it.itemId) to it.toState() } }.changesOnly()

    override fun observeDownloaded(): Flow<List<DownloadedMedia>> = table.observe()
        .map { rows -> rows.filter { it.status == STATUS_DOWNLOADED } }
        .distinctUntilChanged()
        .map { finished -> finished.mapNotNull { it.toDownloaded() } }
        .changesOnly()

    override fun observeRecords(): Flow<List<DownloadRecord>> =
        table.observe().map { rows ->
            rows.mapNotNull { row -> playlistItemFrom(row)?.let { DownloadRecord(it, row.toState()) } }
        }.changesOnly()

    private fun <T> Flow<T>.changesOnly(): Flow<T> = distinctUntilChanged().flowOn(Dispatchers.Default).conflate()

    override suspend fun get(id: MediaItemId): DownloadState =
        dao.get(id.value)?.toState() ?: DownloadState.NotDownloaded

    override suspend fun put(item: PlayableItem, state: DownloadState, audioOnly: Boolean) {
        dao.putKeepingFacts(state.toEntity(item, audioOnly))
    }

    /**
     * The request behind ANY row, not just a finished one.
     *
     * A retry starts from a failed row and a cancel reports on a running one, and neither is
     * reachable through [observeDownloaded] — which by design only knows about downloads that
     * completed.
     */
    override suspend fun request(id: MediaItemId): DownloadRequest? {
        val row = dao.get(id.value) ?: return null
        return DownloadRequest(playlistItemFrom(row) ?: return null, row.audioOnly)
    }

    override suspend fun remove(id: MediaItemId): DownloadState = get(id).also { dao.delete(id.value) }

    override suspend fun noteOpened(id: MediaItemId): Boolean = dao.noteOpened(id.value, clock().toEpochMilli()) > 0

    override suspend fun rememberSkipSegments(id: MediaItemId, segments: List<SkipSegment>) {
        dao.setSkipSegments(id.value, encodeSkipSegments(segments))
    }

    private fun DownloadEntity.toState(): DownloadState = when (status) {
        STATUS_DOWNLOADING -> DownloadState.Downloading(downloadedBytes, totalBytes)
        STATUS_DOWNLOADED -> DownloadState.Downloaded(
            localPath.orEmpty(),
            audioOnly,
            sponsorSegmentsCut,
            videoHeight?.takeIf { it > 0 }.takeUnless { audioOnly },
        )
        STATUS_FAILED -> DownloadState.Failed(failureReason.orEmpty())
        else -> DownloadState.NotDownloaded
    }

    /** Null unless the row is a finished download that still describes a playable item. */
    private fun DownloadEntity.toDownloaded(): DownloadedMedia? {
        if (status != STATUS_DOWNLOADED) return null
        val path = localPath?.takeIf { it.isNotEmpty() } ?: return null
        return DownloadedMedia(
            playlistItemFrom(this) ?: return null,
            path,
            audioOnly,
            sponsorSegmentsCut,
            decodeSkipSegments(skipSegments),
            downloadedAtEpochMs?.let(Instant::ofEpochMilli),
            openedAtEpochMs?.let(Instant::ofEpochMilli),
            videoHeight?.takeIf { it > 0 }.takeUnless { audioOnly },
        )
    }

    private fun DownloadState.toEntity(item: PlayableItem, requestedAudioOnly: Boolean): DownloadEntity {
        val (playbackType, handleValue) = item.handle.typeAndHandle()
        val media = item.item
        return DownloadEntity(
            itemId = media.id.value,
            status = statusKey(),
            downloadedBytes = (this as? DownloadState.Downloading)?.downloadedBytes ?: 0,
            totalBytes = (this as? DownloadState.Downloading)?.totalBytes,
            localPath = (this as? DownloadState.Downloaded)?.localPath,
            failureReason = (this as? DownloadState.Failed)?.reason,
            // A finished download states its own variant; anything else records what was ASKED for,
            // which is the only thing a retry can go on. Writing false for a running or failed row
            // meant retrying an audio-only download quietly fetched the whole video.
            audioOnly = (this as? DownloadState.Downloaded)?.audioOnly ?: requestedAudioOnly,
            sponsorSegmentsCut = (this as? DownloadState.Downloaded)?.sponsorSegmentsCut ?: false,
            downloadedAtEpochMs = (this as? DownloadState.Downloaded)?.let { clock().toEpochMilli() },
            videoHeight = (this as? DownloadState.Downloaded)?.height,
            title = media.title,
            author = media.author,
            publisher = media.publisher,
            thumbnailUrl = media.thumbnailUrl?.value,
            sourceId = media.sourceId.value,
            contentKind = media.contentKind.name,
            // The listing's own facts, or they are lost the moment the row is written -- see
            // PlaylistItemColumns.
            viewsText = media.viewsText,
            publishedText = media.publishedText,
            publishedAtEpochMs = media.publishedAt?.toEpochMilli(),
            durationMs = media.duration?.inWholeMilliseconds,
            sourceUrl = media.sourceUrl?.value,
            membersOnly = media.membersOnly,
            albumId = media.album?.id,
            albumTitle = media.album?.title,
            playbackType = playbackType,
            handle = handleValue,
            mediaUrl = media.mediaUrl?.storedValue(),
        )
    }

    private fun DownloadState.statusKey(): String = when (this) {
        DownloadState.NotDownloaded -> STATUS_NOT_DOWNLOADED
        is DownloadState.Downloading -> STATUS_DOWNLOADING
        is DownloadState.Downloaded -> STATUS_DOWNLOADED
        is DownloadState.Failed -> STATUS_FAILED
    }

    private companion object {
        const val STATUS_NOT_DOWNLOADED = "not_downloaded"
        const val STATUS_DOWNLOADING = "downloading"
        const val STATUS_DOWNLOADED = "downloaded"
        const val STATUS_FAILED = "failed"
    }
}

internal fun encodeSkipSegments(segments: List<SkipSegment>): String =
    segments.joinToString(",") { segment ->
        val category = segment.category?.let { "-${it.id}" }.orEmpty()
        "${segment.start.inWholeMilliseconds}-${segment.end.inWholeMilliseconds}$category"
    }

internal fun decodeSkipSegments(encoded: String?): List<SkipSegment> =
    encoded.orEmpty().split(',').mapNotNull { stored ->
        val parts = stored.split('-')
        val startMs = parts[0].toLongOrNull() ?: return@mapNotNull null
        val endMs = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
        val category = parts.getOrNull(2)?.let(SkipCategory::fromId)
        runCatching { SkipSegment(startMs.milliseconds, endMs.milliseconds, category) }.getOrNull()
    }
