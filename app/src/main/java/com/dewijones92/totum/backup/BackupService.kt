package com.dewijones92.totum.backup

import com.dewijones92.totum.ai.FOR_YOU_PLAYLIST
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.Backup
import com.dewijones92.totum.data.backup.BackupGroup
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.BackupPlaylist
import com.dewijones92.totum.data.backup.BackupProgress
import com.dewijones92.totum.data.backup.BackupSubscription
import com.dewijones92.totum.data.backup.groupsForBackup
import com.dewijones92.totum.data.backup.queueEntries
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toLabels
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.group.SourceGroupStore
import com.dewijones92.totum.data.history.HistoryEntry
import com.dewijones92.totum.data.history.PlayHistoryStore
import com.dewijones92.totum.data.labels.LabelBook
import com.dewijones92.totum.data.playlist.LocalPlaylistStore
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.QueueStore
import com.dewijones92.totum.data.subscription.SubscriptionStore
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import com.dewijones92.totum.domain.canonicalItemId
import com.dewijones92.totum.playback.PlaybackProgressStore
import com.dewijones92.totum.queue.QueueRestored
import com.dewijones92.totum.stars.STARRED_PLAYLIST
import com.dewijones92.totum.stars.STARRED_PLAYLIST_NAME
import com.dewijones92.totum.stars.observeYourPlaylists
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.Instant

/**
 * Gathers everything worth keeping into a [Backup], and puts it back.
 *
 * Lives in `:app` rather than `:core:data` because a backup spans every store plus the
 * preferences, and the only place that knows about all of them is the graph that wires
 * them. The *format* is in `:core:data` so it can be tested without any of this.
 *
 * **YouTube channel subscriptions are not in the file.** They live in the signed-in
 * account, not on the device, so they come back by signing in — putting a stale copy in a
 * backup would let it disagree with the account, and the account is the truth.
 */
class BackupService(
    private val subscriptions: SubscriptionStore,
    private val playlists: LocalPlaylistStore,
    private val queueStore: QueueStore,
    private val progress: PlaybackProgressStore,
    private val settings: BackupSettings,
    private val appVersion: String,
    private val now: () -> Long = System::currentTimeMillis,
    private val extras: Extras = Extras(),
) {
    data class Extras(
        val groups: SourceGroupStore? = null,
        val history: PlayHistoryStore? = null,
        val downloads: DownloadManager? = null,
        val places: Flow<*>? = null,
        val runningQueue: (suspend (List<QueueEntry>) -> QueueRestored)? = null,
        val others: List<Pair<String, Flow<*>>> = emptyList(),
        val alarmsUntouched: () -> Boolean = { true },
        val restoredOnANewPhone: (settings: Map<String, String>) -> Unit = {},
        /** Its list belongs to this device alone, so it goes back as itself and not as a playlist to share. */
        val forYouName: String? = null,
        val labels: LabelBook? = null,
    )

    companion object {
        const val PLACES = "progress"
    }

    /** Reads and writes the settings a backup carries, without knowing what they mean. */
    interface BackupSettings {
        fun export(): Map<String, String>
        fun restore(values: Map<String, String>)
    }

    /** Only the playlists, in the same format, so that the same restore puts them back. */
    suspend fun createOfPlaylists(): Backup = Backup(
        createdAtEpochMs = now(),
        appVersion = appVersion,
        subscriptions = emptyList(),
        playlists = playlistsNow(),
    )

    private suspend fun playlistsNow(): List<BackupPlaylist> = playlists.observePlaylists().first().map { playlist ->
        BackupPlaylist(playlist.name, playlists.observeItems(playlist.id).first().map { it.toBackup() })
    }

    /** Nothing played and no playlist made. The launch prompt then offers a restore instead of a backup. */
    suspend fun isANewPhone(): Boolean = extras.history?.observe()?.first()?.isEmpty() == true &&
        playlists.cameFromElsewhere().let { theirs ->
            playlists.observeYourPlaylists().first().all { it.id in theirs }
        }

    /** A history can be cleared on a phone in daily use, so a restore looks for any other sign of use as well. */
    private suspend fun showsNoUse(): Boolean = isANewPhone() &&
        playlists.cameFromElsewhere().let { theirs ->
            playlists.observePlaylists().first().all { it.itemCount == 0 || it.id in theirs }
        } &&
        subscriptions.observeSubscriptions().first().isEmpty() &&
        progress.savedPlaces().isEmpty() &&
        extras.alarmsUntouched()

    fun changes(): List<Pair<String, Flow<*>>> = listOfNotNull(
        "subscriptions" to subscriptions.observeSubscriptions(),
        "playlists" to playlists.observePlaylists(),
        PLACES to (extras.places ?: progress.observeStates()),
        extras.groups?.let { "groups" to it.observeGroups() },
        extras.history?.let { "history" to it.observe() },
        extras.downloads?.let { "cancelledDownloads" to it.cancelledByUser },
        extras.labels?.let { "labels" to it.observeByHand() },
    ) + extras.others

    /** [reading] is told the name of each list before it is read. */
    suspend fun create(includeQueue: Boolean = true, reading: (String) -> Unit = {}): Backup {
        reading("subscriptions")
        val followed = subscriptions.observeSubscriptions().first().map { it.toBackup() }
        reading("playlists")
        val lists = playlistsNow()
        reading("history")
        val played = extras.history?.observe()?.first().orEmpty().map { it.toBackup() }
        reading("progress")
        val places = progress.savedPlaces().mapNotNull { (id, place) -> place.state.toBackup(id, place.savedAtEpochMs) }
        reading("settings and groups")
        val queued = if (includeQueue) queueStore.load().entries else emptyList()
        return Backup(
            createdAtEpochMs = now(),
            appVersion = appVersion,
            subscriptions = followed,
            playlists = lists,
            history = played,
            queue = queued.map { it.item.toBackup() },
            queueGroups = queued.groupsForBackup(),
            progress = places,
            settings = settings.export(),
            groups = extras.groups?.observeGroups()?.first().orEmpty().map { group ->
                BackupGroup(group.name, group.sources.map { it.toBackup(subscribedAtEpochMs = null) }, group.id.value)
            },
            cancelledDownloads = extras.downloads?.cancelledByUser?.value.orEmpty().map { it.value }.sorted(),
            labels = extras.labels?.observeByHand()?.first()?.toBackup().orEmpty(),
        ).also { Diag.log("backup", "created: ${it.summary()}") }
    }

    /**
     * Applies [backup]. Additive: nothing already on the device is removed, because a
     * restore that quietly replaced a library would be unforgivable with the wrong file.
     * The queue is the exception — an order cannot be merged — and is replaced only when
     * the backup has one. On a phone that shows no use, a ready-made alarm the backup shows was deleted goes too.
     */
    private suspend fun restorePlaylists(backup: Backup): Int {
        val existing = playlists.observePlaylists().first().associate { it.name to it.id }
        var created = 0
        backup.playlists.asReversed().forEach { playlist ->
            val id = when {
                playlist.name == STARRED_PLAYLIST_NAME -> STARRED_PLAYLIST.also { playlists.ensure(it, playlist.name) }
                playlist.name == extras.forYouName -> FOR_YOU_PLAYLIST.also { playlists.ensure(it, playlist.name) }
                else -> existing[playlist.name] ?: playlists.create(playlist.name).also { created++ }
            }
            playlist.items.mapNotNull { it.toPlayable() }.forEach { playlists.addItem(id, it) }
            Diag.log("backup", "playlist \"${playlist.name}\": ${playlist.items.size} item(s) merged into ${id.value}")
        }
        return created
    }

    suspend fun restore(backup: Backup): RestoreSummary {
        val ontoANewPhone = showsNoUse()
        Diag.log("backup", "dewidebug restoring onto a new phone=$ontoANewPhone, judged before anything is written")
        var restoredSubscriptions = 0
        backup.subscriptions.forEach { entry ->
            val source = entry.toSource() ?: return@forEach
            if (subscriptions.contains(source.id)) return@forEach
            // No items: they arrive on the next refresh. Re-fetching every feed here would
            // make a restore slow and able to fail halfway.
            subscriptions.saveSource(
                Subscription(source, Instant.ofEpochMilli(entry.subscribedAtEpochMs ?: now())),
                items = emptyList(),
            )
            restoredSubscriptions++
        }

        val restoredPlaylists = playlists.fromABackup { restorePlaylists(backup) }

        val keptNewer = restoreProgress(backup)

        val groups = restoreGroups(backup.groups)

        if (backup.settings.isNotEmpty()) settings.restore(backup.settings.withQuietGroupsAs(groups.idsHere))
        if (ontoANewPhone) extras.restoredOnANewPhone(backup.settings)

        return RestoreSummary(
            subscriptions = restoredSubscriptions,
            playlists = restoredPlaylists,
            progressEntries = backup.progress.size - keptNewer,
            keptNewer = keptNewer,
            groupMembers = groups.membersAdded,
            history = restoreHistory(backup.history),
            cancelledDownloads = restoreCancelled(backup.cancelledDownloads),
            labels = extras.labels?.addFromABackup(backup.labels.toLabels()) ?: 0,
            queue = restoreQueue(backup),
        ).also { Diag.log("backup", "restored: $it") }
    }

    private suspend fun restoreQueue(backup: Backup): QueueRestored? {
        if (backup.queue.isEmpty()) return null
        val entries = backup.queueEntries()
        if (entries.size < backup.queue.size) {
            Diag.warn(
                "backup",
                "dewidebug ${backup.queue.size - entries.size} of the backup's ${backup.queue.size} queue row(s) " +
                    "cannot be read" + if (entries.isEmpty()) "; the queue is left as it is" else "",
            )
        }
        if (entries.isEmpty()) return null
        Diag.log(
            "backup",
            "dewidebug the backup's queue: ${entries.size} row(s), ${entries.count { it.group != null }} of them in " +
                "${entries.mapNotNullTo(HashSet()) { it.group?.id }.size} group(s); " +
                "the file names ${backup.queueGroups.size} group(s)",
        )
        extras.runningQueue?.let { return it(entries) }
        queueStore.replace(QueueSnapshot(entries))
        return QueueRestored.AfterARestart(entries.size)
    }

    private suspend fun restoreProgress(backup: Backup): Int {
        val keptNewer = backup.progress.count { entry ->
            val state = when (entry.completedAtEpochMs) {
                null -> PlayState.InProgress(entry.positionMs.coerceAtLeast(0), entry.durationMs)
                else -> PlayState.Played
            }
            val savedAt = entry.updatedAtEpochMs ?: backup.createdAtEpochMs
            !progress.restore(MediaItemId(canonicalItemId(entry.itemId)), state, savedAt)
        }
        Diag.log(
            "backup",
            "dewidebug progress: ${backup.progress.size - keptNewer} of ${backup.progress.size} place(s) restored, " +
                "$keptNewer kept because this phone's was newer, " +
                "${backup.progress.count { it.updatedAtEpochMs == null }} had no time of their own " +
                "(judged by the backup's, ${backup.createdAtEpochMs})",
        )
        return keptNewer
    }

    /** [idsHere]: the id a group had in the file, to the one it has on this phone. */
    private class RestoredGroups(val membersAdded: Int, val idsHere: Map<String, String>)

    private suspend fun restoreGroups(groups: List<BackupGroup>): RestoredGroups {
        val store = extras.groups ?: return RestoredGroups(0, emptyMap())
        var added = 0
        val idsHere = mutableMapOf<String, String>()
        groups.forEach { group ->
            val existing = store.observeGroups().first().firstOrNull { it.name == group.name }
            val id = existing?.id ?: store.create(group.name)
            group.id?.let { idsHere[it] = id.value }
            val members = existing?.sources.orEmpty().mapTo(mutableSetOf()) { it.id }
            group.sources.mapNotNull { it.toSource() }.filterNot { it.id in members }.forEach { source ->
                store.toggleMember(id, source)
                added++
            }
        }
        return RestoredGroups(added, idsHere)
    }

    private fun restoreCancelled(ids: List<String>): Int {
        val downloads = extras.downloads ?: return 0
        val restored = ids.filter { it.isNotBlank() }.map(::MediaItemId)
        if (restored.isNotEmpty()) downloads.rememberCancelled(restored)
        Diag.log("backup", "dewidebug restored ${restored.size} remembered cancel(s) of ${ids.size} in the file")
        return restored.size
    }

    private suspend fun restoreHistory(items: List<BackupItem>): Int {
        val store = extras.history ?: return 0
        val known = store.observe().first().mapTo(mutableSetOf()) { it.item.id }
        val missing = items.mapNotNull { it.toPlayable() }.filterNot { it.item.id in known }
        store.restore(missing.map { HistoryEntry(it, on = null) })
        val held = store.observe().first().mapTo(mutableSetOf()) { it.item.id }
        val restored = missing.count { it.item.id in held }
        Diag.log("backup", "history: $restored of ${missing.size} put back, under the ${known.size} of this phone")
        return restored
    }

    data class RestoreSummary(
        val subscriptions: Int,
        val playlists: Int,
        val progressEntries: Int,
        val groupMembers: Int = 0,
        val history: Int = 0,
        val cancelledDownloads: Int = 0,
        val labels: Int = 0,
        val keptNewer: Int = 0,
        val queue: QueueRestored? = null,
    )
}

private fun Backup.summary() =
    "${subscriptions.size} subs, ${playlists.size} playlists, ${queue.size} queued in ${queueGroups.size} groups, " +
        "${progress.size} progress, ${groups.size} groups, ${history.size} history, " +
        "${cancelledDownloads.size} cancelled downloads, ${labels.size} labels set by hand"

private fun Subscription.toBackup() = source.toBackup(subscribedAt.toEpochMilli())

internal fun MediaSource.toBackup(subscribedAtEpochMs: Long?) = BackupSubscription(
    id = id.value,
    title = title,
    url = when (this) {
        is MediaSource.PodcastFeed -> feedUrl.value
        is MediaSource.VideoChannel -> channelUrl.value
    },
    kind = when (this) {
        is MediaSource.PodcastFeed -> "podcast"
        is MediaSource.VideoChannel -> "channel"
    },
    subscribedAtEpochMs = subscribedAtEpochMs,
    publisher = (this as? MediaSource.PodcastFeed)?.publisher,
)

private fun PlayState.toBackup(id: MediaItemId, savedAt: Long?): BackupProgress? = when (this) {
    PlayState.Unplayed -> null
    is PlayState.InProgress -> BackupProgress(id.value, positionMs, durationMs, updatedAtEpochMs = savedAt)
    PlayState.Played ->
        BackupProgress(id.value, positionMs = 0, completedAtEpochMs = savedAt ?: 1, updatedAtEpochMs = savedAt)
}

/** Null for a URL that no longer parses, rather than a subscription that can never load. */
private fun BackupSubscription.toSource(): MediaSource? {
    val parsed = HttpUrl.parse(url) ?: return null
    return if (kind == "channel") {
        MediaSource.VideoChannel(SourceId(id), title, parsed)
    } else {
        MediaSource.PodcastFeed(SourceId(id), title, parsed, websiteUrl = null, publisher = publisher)
    }
}
