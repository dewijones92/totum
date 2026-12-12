package com.dewijones92.totum.database

import androidx.sqlite.db.SupportSQLiteDatabase

private val ITEM_TABLES = listOf("queue_items", "play_history", "downloads", "local_playlist_items")

private val COLUMNS_ADDED_AT: Map<Int, List<Pair<String, String>>> = mapOf(
    26 to ITEM_TABLES.flatMap { listOf(it to "albumId", it to "albumTitle") },
    27 to listOf("downloads" to "downloadedAtEpochMs", "downloads" to "openedAtEpochMs"),
    28 to listOf("queue_items" to "addedAtEpochMs"),
    29 to listOf("podcast_episodes" to "availableUntilEpochMs"),
    30 to listOf("downloads" to "videoHeight"),
    31 to listOf("play_history" to "playedOnId", "play_history" to "playedOnLabel"),
    32 to listOf(
        "podcast_feeds" to "etag",
        "podcast_feeds" to "lastModified",
        "podcast_feeds" to "syncGeneration",
        "podcast_episodes" to "chaptersUrl",
    ),
)

internal fun SupportSQLiteDatabase.rollBackTo(version: Int) {
    require(version >= OLDEST_ROLLBACK) { "rollBackTo knows only the columns added after v$OLDEST_ROLLBACK" }
    COLUMNS_ADDED_AT.filterKeys { it > version }.values.flatten().forEach { (table, column) ->
        execSQL("ALTER TABLE $table DROP COLUMN $column")
    }
    execSQL("PRAGMA user_version = $version")
}

private const val OLDEST_ROLLBACK = 25
