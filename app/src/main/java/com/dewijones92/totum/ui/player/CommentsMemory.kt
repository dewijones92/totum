package com.dewijones92.totum.ui.player

import com.dewijones92.totum.innertube.comments.Comment
import com.dewijones92.totum.innertube.comments.CommentSort
import com.dewijones92.totum.ui.player.WatchViewModel.CommentsState
import com.dewijones92.totum.ui.player.WatchViewModel.RepliesState

internal data class CachedCommentsPage(
    val comments: List<Comment>,
    val moreToken: String?,
)

internal data class VideoCommentsEntry(
    val selectedSort: CommentSort = CommentSort.TOP,
    val sortTokens: Map<CommentSort, String> = emptyMap(),
    val totalCountText: String? = null,
    val pages: Map<CommentSort, CachedCommentsPage> = emptyMap(),
    val cachedReplies: Map<String, RepliesState.Loaded> = emptyMap(),
    val expandedReplyIds: Set<String> = emptySet(),
    val disabled: Boolean = false,
) {
    fun availableSorts(): Set<CommentSort> =
        if (CommentSort.NEWEST in sortTokens || CommentSort.NEWEST in pages) {
            setOf(CommentSort.TOP, CommentSort.NEWEST)
        } else {
            emptySet()
        }

    fun toLoadedState(sort: CommentSort = selectedSort): CommentsState.Loaded? {
        val page = pages[sort] ?: return null
        return CommentsState.Loaded(
            comments = page.comments,
            sort = sort,
            availableSorts = availableSorts(),
            totalCountText = totalCountText,
            moreToken = page.moreToken,
        )
    }

    fun expandedReplies(): Map<String, RepliesState> =
        expandedReplyIds.mapNotNull { id -> cachedReplies[id]?.let { id to it } }.toMap()
}

internal class CommentsMemory(private val maxEntries: Int = MAX_CACHED_VIDEOS) {
    private val entries = LinkedHashMap<String, VideoCommentsEntry>()

    fun get(videoId: String): VideoCommentsEntry? {
        val entry = entries.remove(videoId) ?: return null
        entries[videoId] = entry
        return entry
    }

    fun put(videoId: String, entry: VideoCommentsEntry) {
        entries.remove(videoId)
        entries[videoId] = entry
        while (entries.size > maxEntries) {
            val oldest = entries.keys.first()
            entries.remove(oldest)
        }
    }

    fun update(videoId: String, transform: (VideoCommentsEntry) -> VideoCommentsEntry): VideoCommentsEntry {
        val updated = transform(get(videoId) ?: VideoCommentsEntry())
        put(videoId, updated)
        return updated
    }

    fun remove(videoId: String) {
        entries.remove(videoId)
    }

    private companion object {
        const val MAX_CACHED_VIDEOS = 20
    }
}

internal fun dedupeComments(existing: List<Comment>, incoming: List<Comment>): List<Comment> {
    if (incoming.isEmpty()) return existing
    val seen = existing.mapTo(HashSet(existing.size)) { it.id }
    val fresh = incoming.filter { seen.add(it.id) }
    return if (fresh.isEmpty()) existing else existing + fresh
}
