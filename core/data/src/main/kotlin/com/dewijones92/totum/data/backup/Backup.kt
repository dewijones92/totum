package com.dewijones92.totum.data.backup

import kotlinx.serialization.Serializable

/**
 * Everything about this app that isn't re-downloadable, as one JSON file.
 *
 * **Decisions, stated because they are commitments rather than details:**
 *
 * *Records, not media.* Downloaded audio and video are deliberately excluded. They are
 * re-fetchable by definition, and including them turns a backup you can email into
 * gigabytes you cannot. What cannot be recovered is the *choices* — what you subscribed
 * to, what you queued, what you already listened to — so that is what this holds.
 *
 * *Versioned, and refuses the future.* A file written by a newer build is rejected rather
 * than half-read: silently skipping fields it does not recognise would restore an
 * incomplete library and call it success. Older files are fine — an absent section simply
 * restores nothing.
 *
 * *Additive on restore, except the queue.* Restoring never deletes what is already on the
 * device, because a restore that quietly replaced a library would be unforgivable if it
 * were the wrong file. The queue is the exception: it is an ordered position, not a set,
 * and merging two queues produces an order neither one asked for — so a backup's queue
 * replaces the current one, and only when it has one.
 */
@Serializable
public data class Backup(
    val version: Int = CURRENT_VERSION,
    /** When it was taken: what the user picks by, and the age of any progress entry with no time of its own. */
    val createdAtEpochMs: Long = 0,
    val appVersion: String = "",
    val subscriptions: List<BackupSubscription> = emptyList(),
    val playlists: List<BackupPlaylist> = emptyList(),
    val history: List<BackupItem> = emptyList(),
    val queue: List<BackupItem> = emptyList(),
    val progress: List<BackupProgress> = emptyList(),
    val settings: Map<String, String> = emptyMap(),
    val groups: List<BackupGroup> = emptyList(),
    val cancelledDownloads: List<String> = emptyList(),
    val queueGroups: List<BackupQueueGroup> = emptyList(),
    /** Only what a person set. What a feed or a video says of itself is read again. */
    val labels: List<BackupLabel> = emptyList(),
) {
    public companion object {
        /**
         * Bumped only when an older build could not read the file correctly. Adding an
         * optional section does not need a bump: an old build ignores it, and a new build
         * reading an old file sees the default.
         */
        public const val CURRENT_VERSION: Int = 1
    }
}

/** A subscribed feed or channel. The URL is what actually re-creates it. */
@Serializable
public data class BackupSubscription(
    val id: String,
    val title: String,
    val url: String,
    /** "podcast" or "channel" — which pillar it belongs to. */
    val kind: String,
    val subscribedAtEpochMs: Long? = null,
    /**
     * The network behind a show. Null for a channel, and optional like every field added since,
     * so an older file restores with the defaults it was written with.
     *
     * A restored feed heals on its next refresh, unlike a restored queue row — but "the show's page
     * has no publisher until something refreshes it" is a worse first impression than carrying one
     * string, and the file already carries the same fact for every item.
     */
    val publisher: String? = null,
)

@Serializable
public data class BackupPlaylist(
    val name: String,
    val items: List<BackupItem> = emptyList(),
)

/**
 * One playable thing, flattened. The same shape as the app's denormalized rows, so a
 * restored queue entry or playlist item is indistinguishable from one that never left.
 */
@Serializable
public data class BackupItem(
    val itemId: String,
    val sourceId: String,
    val title: String,
    val author: String? = null,
    val thumbnailUrl: String? = null,
    val mediaUrl: String? = null,
    val contentKind: String,
    val playbackType: String,
    val handle: String? = null,
    /**
     * What the listing said, kept because nothing can reconstruct it from a restored row.
     *
     * Optional and defaulted, which this format explicitly allows without a version bump: an older
     * build ignores them and a newer build reading an older file sees the defaults, which is exactly
     * what a backup taken before this contained.
     */
    val durationMs: Long? = null,
    val sourceUrl: String? = null,
    val membersOnly: Boolean = false,

    /**
     * The show's publisher, for the same reason as the fields above and with a sharper edge: a
     * podcast enclosure is never re-resolved, and a restored queue or playlist row is never synced
     * back from its feed, so a name dropped here is dropped for ever. This was the SIXTH
     * persistence format and the one the v22 change missed.
     */
    val publisher: String? = null,
    val albumId: String? = null,
    val albumTitle: String? = null,
    val publishedAtMs: Long? = null,
    val publishedText: String? = null,
    val viewsText: String? = null,
)

/**
 * How far through something you got, or that you finished it. [updatedAtEpochMs] is when the
 * device saved it, which decides whether a restore may replace what a phone holds; null in a file
 * from before it was recorded.
 */
@Serializable
public data class BackupProgress(
    val itemId: String,
    val positionMs: Long,
    val durationMs: Long? = null,
    val completedAtEpochMs: Long? = null,
    val updatedAtEpochMs: Long? = null,
)

/** Who talks and whether it is a clip (ADR 343), of one item or, with [ofMaker], of all from a channel or show. */
@Serializable
public data class BackupLabel(
    val id: String,
    val ofMaker: Boolean = false,
    val voices: String? = null,
    val clip: Boolean? = null,
)

@Serializable
public data class BackupQueueGroup(val id: String, val title: String, val itemIds: List<String>)

/** [id] is the group's own on the phone that wrote the file, because a setting can name a group by it. */
@Serializable
public data class BackupGroup(
    val name: String,
    val sources: List<BackupSubscription> = emptyList(),
    val id: String? = null,
)
