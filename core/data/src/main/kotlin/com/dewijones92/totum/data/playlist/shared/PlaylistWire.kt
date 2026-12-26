package com.dewijones92.totum.data.playlist.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

public val SharedPlaylistJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

public object Does {
    public const val MAKE: String = "make"
    public const val RENAME: String = "rename"
    public const val DELETE: String = "delete"
    public const val ADD: String = "add"
    public const val REMOVE: String = "remove"
    public const val BRING_BACK: String = "bring-back"
}

/**
 * One thing a person did to a playlist. [does] is a word and not an enum, so that a Pi which does not know a newer
 * word can say so and take the rest.
 */
@Serializable
public data class PlaylistChange(
    val does: String,
    val list: String,
    val key: String? = null,
    /** Every make and add has a mark of its own; a remove or delete names the marks its device had seen. */
    val mark: String? = null,
    val saw: List<String> = emptyList(),
    val name: String? = null,
    val createdAtMs: Long? = null,
    /** The key this item stands behind: null is the end of the list, [AT_THE_FRONT] is the front. */
    val after: String? = null,
    /** For a make: the lists of the same name that the device already had, which this one is not. */
    val apart: List<String> = emptyList(),
    val fromBackup: Boolean = false,
    /** What to call the only device that holds this file; null for anything that can be fetched. */
    val onlyOn: String? = null,
    val by: String? = null,
    /** For an add. Missing when the item was removed again before the add was sent. */
    val item: JsonObject? = null,
) {
    public companion object {
        public const val AT_THE_FRONT: String = ""
    }
}

@Serializable
public data class PlaylistAsk(
    val heard: String? = null,
    val batch: String? = null,
    val changes: List<PlaylistChange> = emptyList(),
    /** Only whether the Pi knows this route, and its number. */
    val peek: Boolean = false,
    /** All there is, whole. With [heard], the Pi also says what is left, so that no removal is lost on the way. */
    val fromTheStart: Boolean = false,
)

@Serializable
public data class PlaylistNews(
    val number: String,
    val lists: List<ListNews> = emptyList(),
    val goneLists: List<String> = emptyList(),
    /** For a device that was away longer than removals are remembered or asks from the start: the rest was removed. */
    val onlyThese: Map<String, List<String>>? = null,
    /** A list a device named, and the one it became part of. */
    val joined: Map<String, String> = emptyMap(),
    val notKnown: List<Int> = emptyList(),
    val refused: List<Int> = emptyList(),
    val more: Boolean = false,
    /** The number the device held is not one of this Pi's: it says again what it has, and nothing is removed. */
    val joinAgain: Boolean = false,
    val deleted: List<DeletedPlaylist>? = null,
)

@Serializable
public data class ListNews(
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val marks: List<String> = emptyList(),
    val items: List<ItemNews> = emptyList(),
    val gone: List<String> = emptyList(),
)

@Serializable
public data class ItemNews(
    val key: String,
    val marks: List<String>,
    val place: Long,
    val onlyOn: String? = null,
    /** Left out when the device that asks must have it already. */
    val item: JsonObject? = null,
)

@Serializable
public data class DeletedPlaylist(
    val id: String,
    val name: String,
    val items: Int,
    val deletedAtMs: Long,
    val by: String? = null,
)
