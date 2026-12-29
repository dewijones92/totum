package com.dewijones92.totum.uploads

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.common.isYouTubeShortLink
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.queue.GroupSpot
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
data class WatchedGroup(val groupId: String, val shuffle: Pin.ShuffleAllOf, val seen: Set<String>)

@Serializable
data class UploadsState(
    val groups: Map<String, WatchedGroup> = emptyMap(),
    val inboxSeen: Map<String, List<String>> = emptyMap(),
)

sealed interface UploadsLook {
    data class Feed(val items: List<MediaItem>) : UploadsLook
    data class Page(val items: List<MediaItem>) : UploadsLook
    data object FeedGone : UploadsLook
    data object NotRead : UploadsLook

    val read: List<MediaItem>?
        get() = when (this) {
            is Feed -> items
            is Page -> items
            FeedGone, NotRead -> null
        }

    fun unseenBy(known: Set<String>): List<MediaItem> {
        val items = read.orEmpty()
        val newestFirst = this is Page && items.any { it.id.value in known }
        return if (newestFirst) items.takeWhile { it.id.value !in known } else items.filter { it.id.value !in known }
    }
}

interface UploadsStore {
    suspend fun load(): UploadsState
    suspend fun save(state: UploadsState)
}

data class InboxSources(val sources: List<MediaSource>, val complete: Boolean)

interface UploadsQueue {
    suspend fun ready() {}
    fun groupIds(): Set<String>
    fun add(group: QueueGroup, items: List<PlayableItem>, spot: GroupSpot): Int
}

data class UploadsReport(
    val addedToGroups: Map<String, Int>,
    val addedToInbox: Int,
    val failed: List<String>,
    val unwatched: List<String> = emptyList(),
) {
    val added: Int get() = addedToGroups.values.sum() + addedToInbox
}

class NewUploads(
    private val latest: suspend (MediaSource) -> UploadsLook,
    private val queue: UploadsQueue,
    private val inboxSources: suspend () -> InboxSources,
    private val store: UploadsStore,
    private val adopt: suspend (groupId: String) -> WatchedGroup? = { null },
    private val page: suspend (MediaSource) -> UploadsLook = { UploadsLook.NotRead },
) {
    private val lock = Mutex()

    suspend fun remember(groupId: String, shuffle: Pin.ShuffleAllOf, seen: Collection<MediaItem>) = lock.withLock {
        val state = store.load()
        val watched = WatchedGroup(groupId, shuffle, seen.mapTo(mutableSetOf()) { it.id.value })
        store.save(state.copy(groups = state.groups + (groupId to watched)))
        Diag.log(
            TAG,
            "watching \"${shuffle.title}\" ($groupId) for new uploads: " +
                "${watched.seen.size} known, ${shuffle.sources.size} source(s)",
        )
    }

    suspend fun check(why: String, onlyGroup: String? = null): UploadsReport {
        queue.ready()
        val eligible = if (onlyGroup == null) inboxSources() else InboxSources(emptyList(), complete = false)
        if (!eligible.complete && onlyGroup == null) {
            Diag.log(TAG, "inbox: the source list is incomplete this time; what it remembers is kept")
        }
        val plan = lock.withLock { plan(onlyGroup, eligible) }
        val sources = (plan.groups.flatMap { g -> g.shuffle.sources.mapNotNull { it.toSource() } } + plan.inbox)
            .distinctBy { it.id }
        val fetched = fetchAll(sources)
        val failed = sources.filter { fetched[it.id.value]?.read == null }.map { it.title } + plan.failed
        return lock.withLock { apply(why, plan, fetched, failed) }
    }

    private class Plan(
        val groups: List<WatchedGroup>,
        val inbox: List<MediaSource>,
        val unwatched: List<String>,
        val eligible: Set<String>,
        val failed: List<String>,
    )

    private suspend fun plan(onlyGroup: String?, eligible: InboxSources): Plan {
        val state = store.load()
        val inQueue = queue.groupIds()
        state.groups.values.filter { it.groupId !in inQueue }.forEach {
            Diag.log(TAG, "\"${it.shuffle.title}\" left the queue; no longer watched")
        }
        val adopted = inQueue.filter { it.startsWith(SHUFFLE_PREFIX) && it !in state.groups }.mapNotNull { id ->
            adopt(id).also { found ->
                Diag.log(
                    TAG,
                    if (found == null) {
                        "$id is in the queue but nothing says what it shuffled; not watched"
                    } else {
                        "$id adopted from Recently: ${found.seen.size} queued or played item(s) count as seen"
                    },
                )
            }
        }
        val watched = state.groups.values.filter { it.groupId in inQueue } + adopted
        val groups = watched.filter { onlyGroup == null || it.groupId == onlyGroup }
        val unwatched = listOfNotNull(onlyGroup?.takeIf { id -> watched.none { it.groupId == id } })
        val covered = watched.flatMap { g -> g.shuffle.sources.map { it.id } }.toSet()
        val unreadable = groups.flatMap { g -> g.shuffle.sources.filter { it.toSource() == null }.map { it.title } }
        unreadable.forEach { Diag.warn(TAG, "a shuffled source \"$it\" has no usable link; not checked") }
        val inbox = if (onlyGroup != null) {
            emptyList()
        } else {
            val (free, taken) = eligible.sources.partition { it.id.value !in covered }
            if (taken.isNotEmpty()) {
                Diag.log(
                    TAG,
                    "inbox: ${taken.size} source(s) have a shuffled group in the queue, so their uploads go there " +
                        "(first ${minOf(taken.size, NAMED)}: ${taken.take(NAMED).joinToString { "\"${it.title}\"" }})",
                )
            }
            free
        }
        val known = eligible.sources.mapTo(mutableSetOf()) { it.id.value }
        val keep = if (eligible.complete) known else known + state.inboxSeen.keys
        return Plan(groups, inbox, unwatched, keep, unreadable)
    }

    private suspend fun fetchAll(sources: List<MediaSource>): Map<String, UploadsLook> =
        withContext(PoliteGate.background()) {
            val looks = fetchEach(sources, latest)
            val gone = sources.filter { looks[it.id.value] == UploadsLook.FeedGone }
            if (gone.isEmpty()) return@withContext looks
            val asOutage = gone.size > PAGED_AT_MOST
            Diag.log(
                TAG,
                "dewidebug ${gone.size} channel(s) have no feed any more, " +
                    (if (asOutage) "too many at once: left for the next check" else "their page is read instead") +
                    " (first ${minOf(gone.size, NAMED)}: ${gone.take(NAMED).joinToString { "\"${it.title}\"" }})",
            )
            if (asOutage) looks else looks + fetchEach(gone, page)
        }

    private suspend fun fetchEach(
        sources: List<MediaSource>,
        look: suspend (MediaSource) -> UploadsLook,
    ): Map<String, UploadsLook> = coroutineScope {
        val permits = Semaphore(IN_FLIGHT)
        sources.map { source -> async { source.id.value to permits.withPermit { look(source) } } }.awaitAll().toMap()
    }

    private suspend fun apply(
        why: String,
        plan: Plan,
        fetched: Map<String, UploadsLook>,
        failed: List<String>,
    ): UploadsReport {
        val state = store.load()
        val inboxSeen = state.inboxSeen.filterKeys { it.removeSuffix(PAGE_MEMORY) in plan.eligible }.toMutableMap()
        val addedToGroups = mutableMapOf<String, Int>()
        val groups = state.groups.toMutableMap()
        val stillQueued = queue.groupIds()
        plan.groups.forEach { planned ->
            if (planned.groupId !in stillQueued) {
                Diag.log(TAG, "\"${planned.shuffle.title}\" left the queue during the check; nothing added to it")
                return@forEach
            }
            val group = groups[planned.groupId] ?: planned
            val (updated, added) = refreshGroup(group, fetched)
            groups[group.groupId] = updated
            addedToGroups[group.groupId] = added
            group.shuffle.sources.filter { it.id in plan.eligible }
                .forEach { source -> fetched[source.id]?.let { noteDelivered(inboxSeen, source.id, it) } }
        }
        val firstLooks = mutableListOf<String>()
        val fresh = plan.inbox.flatMap { source -> inboxNews(source, fetched[source.id.value], inboxSeen, firstLooks) }
        if (firstLooks.isNotEmpty()) {
            Diag.log(
                TAG,
                "inbox: first look at ${firstLooks.size} source(s), their existing uploads noted and none added " +
                    "(first ${minOf(firstLooks.size, NAMED)}: ${firstLooks.take(NAMED).joinToString { "\"$it\"" }})",
            )
        }
        val playable = fresh.sortedByDescending { it.publishedAt }.mapNotNull { it.toPlayableOrNull() }
        val inboxAdded = if (playable.isEmpty()) 0 else queue.add(INBOX, playable, GroupSpot.END)
        if (plan.inbox.isNotEmpty() || inboxAdded > 0) {
            Diag.log(
                TAG,
                "inbox: ${plan.inbox.size} source(s) checked, ${fresh.size} new, " +
                    "$inboxAdded added to \"${INBOX.title}\""
            )
        }
        val inQueue = queue.groupIds()
        store.save(UploadsState(groups.filterKeys { it in inQueue }, inboxSeen))
        val moreFailed = if (failed.size > NAMED) " and ${failed.size - NAMED} more" else ""
        return UploadsReport(addedToGroups, inboxAdded, failed, plan.unwatched).also {
            val line = "check ($why): ${it.added} added (groups $addedToGroups, inbox $inboxAdded), " +
                "${failed.size} failed ${failed.take(NAMED)}$moreFailed" +
                if (plan.unwatched.isEmpty()) "" else ", not watched ${plan.unwatched}"
            Diag.log(TAG, line)
            Vitals.set("uploads.lastCheck", "${java.time.Instant.now()} $line")
            Vitals.set(
                "uploads.watchedGroups",
                groups.values.joinToString(" | ") { g -> "${g.shuffle.title} (${g.seen.size} seen)" }
            )
        }
    }

    private fun refreshGroup(group: WatchedGroup, fetched: Map<String, UploadsLook>): Pair<WatchedGroup, Int> {
        val shuffle = group.shuffle
        val items = shuffle.sources.flatMap { fetched[it.id]?.read.orEmpty() }
            .filter { shuffle.includeShorts || !it.isShort }
        val fresh = shuffle.sources.flatMap { fetched[it.id]?.unseenBy(group.seen).orEmpty() }
            .filter { (shuffle.includeShorts || !it.isShort) && !it.membersOnly }
            .sortedByDescending { it.publishedAt }
        val playable = fresh.mapNotNull { it.toPlayableOrNull() }
        val added = if (playable.isEmpty()) {
            0
        } else {
            queue.add(
                QueueGroup(group.groupId, shuffle.title),
                playable,
                GroupSpot.NEXT
            )
        }
        Diag.log(
            TAG,
            "\"${shuffle.title}\": ${items.size} latest, ${fresh.size} new " +
                "(${fresh.joinToString { it.title.take(TITLE_CHARS) }}), $added added to the group",
        )
        return group.copy(seen = group.seen + items.map { it.id.value }) to added
    }

    private fun inboxNews(
        source: MediaSource,
        look: UploadsLook?,
        seen: MutableMap<String, List<String>>,
        firstLooks: MutableList<String>,
    ): List<MediaItem> {
        val got = look?.read ?: return emptyList()
        val feedKey = source.id.value
        val key = if (look is UploadsLook.Page) feedKey + PAGE_MEMORY else feedKey
        val before = seen[key]
        val fromFeed = seen[feedKey].orEmpty()
        noteSeen(seen, key, got)
        if (before == null && got.none { it.id.value in fromFeed }) {
            firstLooks += source.title
            return emptyList()
        }
        val unseen = look.unseenBy(before.orEmpty().toSet() + fromFeed)
        if (look is UploadsLook.Page && feedKey in seen) {
            seen[feedKey] = unseen.map { it.id.value } + fromFeed
        }
        return unseen.filter { !it.isShort && !it.membersOnly }
    }

    private fun noteDelivered(seen: MutableMap<String, List<String>>, sourceId: String, look: UploadsLook) {
        val items = look.read ?: return
        if (look is UploadsLook.Page) noteSeen(seen, sourceId + PAGE_MEMORY, items)
        if (look is UploadsLook.Feed || sourceId in seen) noteSeen(seen, sourceId, items)
    }

    private fun noteSeen(seen: MutableMap<String, List<String>>, sourceId: String, items: List<MediaItem>) {
        val current = items.map { it.id.value }.distinct()
        val inFeed = current.toSet()
        val older = seen[sourceId].orEmpty().filter { it !in inFeed }
        seen[sourceId] = current + older.take(OLDER_KEPT)
    }

    companion object {
        val INBOX = QueueGroup("inbox:new", "📥 New")
        private const val TAG = "uploads"
        private const val SHUFFLE_PREFIX = "shuffle:"
        private const val TITLE_CHARS = 40
        private const val NAMED = 5
        private const val OLDER_KEPT = 200
        private const val IN_FLIGHT = 4
        private const val PAGED_AT_MOST = 20
        private const val PAGE_MEMORY = "#page"
    }
}

private val MediaItem.isShort: Boolean
    get() = contentKind == MediaContentKind.SHORT || mediaUrl?.isYouTubeShortLink() == true
