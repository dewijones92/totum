package com.dewijones92.totum

import android.content.Intent
import androidx.annotation.StringRes
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.canonicalWatchUrl
import com.dewijones92.totum.common.isYouTubeChannelId
import com.dewijones92.totum.common.isYouTubeShortLink
import com.dewijones92.totum.common.youTubeChannelUrl
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.afterSeeing
import com.dewijones92.totum.domain.placeholderTitleFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

internal sealed interface SharedLink {
    val label: String
    val albumPlaylistId: String? get() = null

    data class Video(
        val url: HttpUrl,
        override val albumPlaylistId: String?,
        val isShort: Boolean = false,
    ) : SharedLink {
        override val label: String get() = url.value
    }

    data class Album(override val albumPlaylistId: String) : SharedLink {
        override val label: String get() = albumPlaylistId
    }

    data class Channel(val url: HttpUrl, val id: String?, val name: String?) : SharedLink {
        override val label: String get() = url.value
    }

    data class Playlist(val id: String, val music: Boolean) : SharedLink {
        override val label: String get() = id
    }
}

internal fun sharedLinkIn(rawText: String?): SharedLink? {
    val album = sharedAlbumPlaylistId(rawText)
    sharedVideoLink(rawText)?.let {
        return SharedLink.Video(it.canonicalWatchUrl(), album, isShort = it.isYouTubeShortLink())
    }
    album?.let { return SharedLink.Album(it) }
    return linksIn(rawText).firstNotNullOfOrNull { it.channelOrPlaylist() }
}

private fun HttpUrl.channelOrPlaylist(): SharedLink? {
    val site = host?.lowercase()?.removePrefix("www.")?.removePrefix("m.")
    if (site != YOUTUBE && site != YOUTUBE_MUSIC) return null
    val uri = URI(value)
    val path = uri.rawPath.orEmpty().trim('/').trimEnd { it in SENTENCE_ENDS }.split('/')
    val first = path.first()
    val second = path.getOrNull(1)?.trimEnd { it in SENTENCE_ENDS }?.ifBlank { null }
    return when {
        first == "playlist" -> uri.playlistId()?.let { SharedLink.Playlist(it, music = site == YOUTUBE_MUSIC) }
        first == "channel" -> second?.take(CHANNEL_ID_LENGTH)?.takeIf { it.isYouTubeChannelId() }
            ?.let { id -> youTubeChannelUrl(id)?.let { SharedLink.Channel(it, id, name = null) } }
        first.length > 1 && first.startsWith('@') -> channelAt(first, name = decoded(first))
        first in OLD_CHANNEL_PATHS && second != null -> channelAt("$first/$second", name = decoded(second))
        else -> null
    }
}

private fun URI.playlistId(): String? = rawQuery.orEmpty().split('&')
    .firstOrNull { it.startsWith(LIST) }
    ?.removePrefix(LIST)
    ?.trimEnd { it in SENTENCE_ENDS }
    ?.takeIf { PLAYLIST_ID.matches(it) }

private fun channelAt(path: String, name: String): SharedLink? =
    HttpUrl.parse("https://www.$YOUTUBE/$path")?.let { SharedLink.Channel(it, id = null, name = name) }

private fun decoded(segment: String): String = runCatching { URI(segment).path }.getOrNull() ?: segment

private const val YOUTUBE = "youtube.com"
private const val YOUTUBE_MUSIC = "music.youtube.com"
private const val LIST = "list="
private const val CHANNEL_ID_LENGTH = 24
private val OLD_CHANNEL_PATHS = setOf("c", "user")
private const val SENTENCE_ENDS = ".,)!?;:\"'"
private val PLAYLIST_ID = Regex("(?:PL|UU|FL)[A-Za-z0-9_-]{10,}|WL|LL|LM")

/**
 * The watch URL in a share's text, or null when it carries none.
 *
 * Pulled out of `MainActivity` so it can be tested without an `Intent`. Canonicalised at the door:
 * the URL becomes the video's identity everywhere — MediaItemId, the resolve cache key, what the
 * queue dedupes on — so a share sheet's `?si=` tracking parameter would make it a DIFFERENT video
 * from the same one already queued. Whether it should play at all is [shareArrival]'s question.
 */
internal fun sharedWatchUrl(rawText: String?): HttpUrl? = sharedVideoLink(rawText)?.canonicalWatchUrl()

private fun sharedVideoLink(rawText: String?): HttpUrl? = linksIn(rawText).firstOrNull { it.youTubeVideoId() != null }

/** The link that names a short loses that on its way to one watch address, so what it said is put on the item. */
internal fun MediaItem.sharedAsAShort(link: SharedLink.Video): MediaItem =
    if (link.isShort) copy(contentKind = contentKind.afterSeeing(MediaContentKind.SHORT)) else this

internal fun whyNotPlayable(rawText: String?): String {
    val links = linksIn(rawText)
    if (links.isEmpty()) return "no link in the shared text"
    val hosts = links.joinToString { url -> url.value.substringAfter("://").substringBefore('/').removePrefix("www.") }
    return "${links.size} link(s), none of a kind Totum opens: $hosts"
}

internal fun describeShare(action: String?, mime: String?, hasStream: Boolean, text: String?): String =
    "${action?.substringAfterLast('.') ?: "no action"} mime=${mime ?: "none"} stream=$hasStream " +
        "textLength=${text?.length ?: 0}"

@StringRes
internal fun unplayableShareNotice(action: String?, text: String?): Int? = when {
    linksIn(text).isNotEmpty() -> R.string.share_link_not_opened
    action == Intent.ACTION_SEND -> R.string.share_no_link
    else -> null
}

internal fun logUnplayableShare(share: String, text: String?, via: String) {
    Diag.warn("share", "a share reached the app via $via but nothing plays [$share]: ${whyNotPlayable(text)}")
}

private fun linksIn(rawText: String?): List<HttpUrl> =
    URL_PATTERN.findAll(rawText.orEmpty()).mapNotNull { HttpUrl.parse(it.value) }.toList()

internal fun sharedAlbumPlaylistId(rawText: String?): String? {
    val url = URL_PATTERN.find(rawText ?: return null)?.value ?: return null
    if ("youtube.com/" !in url) return null
    return ALBUM_LIST.find(url)?.groupValues?.get(1)
}

private val ALBUM_LIST = Regex("""[?&]list=(OLAK5uy_[A-Za-z0-9_-]+)""")

/** A share is usually a sentence with a link in it, not a bare URL. */
private val URL_PATTERN = Regex("""https?://\S+""")

/**
 * A queue entry for a shared link that could not be resolved — so the link is not lost.
 *
 * Report 0.1.477 (30 Aug): a link shared with no network spent 53 seconds in yt-dlp retries, was
 * declared unavailable, and vanished. The common cause is a bad connection, not a bad link, and the
 * queue already re-resolves from the watch URL when it plays — so the entry only needs the URL. The
 * title is the id until then; the player shows the real title, because it plays the resolved item.
 * Null for a URL that is not a YouTube video, where there is nothing to queue.
 */
internal fun placeholderFor(url: HttpUrl, sourceId: SourceId): MediaItem? = url.youTubeVideoId()?.let { id ->
    MediaItem(
        id = MediaItemId(id),
        sourceId = sourceId,
        title = placeholderTitleFor(MediaItemId(id)),
        publishedAt = null,
        duration = null,
        mediaUrl = url,
    )
}

internal object SharesInFlight {
    private val jobs: MutableSet<Job> = ConcurrentHashMap.newKeySet()

    val count: Int get() = jobs.size

    @OptIn(DelicateCoroutinesApi::class)
    fun launch(scope: CoroutineScope, work: suspend () -> Unit): Job {
        val job = scope.launch(start = CoroutineStart.ATOMIC) { work() }
        jobs += job
        job.invokeOnCompletion { jobs -= job }
        return job
    }

    suspend fun cancelAndJoinAll(why: String, joinWithinMs: Long): Int {
        val open = jobs.toList()
        if (open.isEmpty()) {
            Diag.log("share", "dewidebug no share still resolving, nothing to cancel: $why")
            return 0
        }
        Diag.warn("share", "dewidebug cancelling ${open.size} share(s) still resolving: $why")
        open.forEach { it.cancel(CancellationException(why)) }
        val joined = withTimeoutOrNull(joinWithinMs) { open.joinAll() } != null
        if (!joined) {
            Diag.warn(
                "share",
                "dewidebug ${open.count { !it.isCompleted }} of ${open.size} cancelled share(s) still running after " +
                    "${joinWithinMs}ms: a call that cannot be interrupted (a yt-dlp extraction) is still inside",
            )
        }
        return open.size
    }
}
