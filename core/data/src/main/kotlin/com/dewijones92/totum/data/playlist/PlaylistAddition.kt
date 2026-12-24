package com.dewijones92.totum.data.playlist

import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId

public data class PlaylistAddition(
    public val id: PlaylistId,
    public val name: String,
    public val added: Int,
    public val already: Int,
    public val couldNot: Int = 0,
)

public suspend fun LocalPlaylistStore.addAll(
    id: PlaylistId,
    name: String,
    items: List<PlayableItem>,
    couldNot: Int = 0,
): PlaylistAddition {
    val added = items.count { addItem(id, it) }
    return PlaylistAddition(id, name, added = added, already = items.size - added, couldNot = couldNot)
}
