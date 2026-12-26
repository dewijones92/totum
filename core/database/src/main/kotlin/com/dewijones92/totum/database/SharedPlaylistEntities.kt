package com.dewijones92.totum.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** What sharing knows of a playlist (ADR 296): what the Pi calls it. */
@Entity(tableName = "shared_playlist_links")
public data class SharedPlaylistLinkEntity(
    @PrimaryKey public val list: String,
    public val shared: String,
    public val marks: String,
)

/** An item the Pi has confirmed. */
@Entity(
    tableName = "shared_playlist_items",
    primaryKeys = ["list", "itemKey"],
    indices = [Index("list", "itemId")],
)
public data class SharedPlaylistItemEntity(
    public val list: String,
    public val itemKey: String,
    public val itemId: String,
    public val marks: String,
    public val onlyOn: String?,
)

/** A change the Pi has not heard yet, in the order it was made: a number is never used twice. */
@Entity(tableName = "shared_playlist_waiting", indices = [Index("shared")])
public data class SharedPlaylistWaitingEntity(
    @PrimaryKey(autoGenerate = true) public val seq: Long,
    public val shared: String,
    public val itemId: String?,
    public val change: String,
)

@Entity(tableName = "shared_playlist_state")
public data class SharedPlaylistStateEntity(
    @PrimaryKey public val id: Int,
    public val state: String,
)

public data class OnlyOnRow(
    public val itemId: String,
    public val onlyOn: String,
)
