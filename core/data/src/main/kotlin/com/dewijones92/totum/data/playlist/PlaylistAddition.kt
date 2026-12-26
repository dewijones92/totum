package com.dewijones92.totum.data.playlist

import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import kotlinx.coroutines.flow.first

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
    // Another device can delete the playlist meanwhile, with all that was just put in it.
    if (observePlaylists().first().none { it.id == id }) {
        return PlaylistAddition(id, name, added = 0, already = 0, couldNot = items.size + couldNot)
    }
    return PlaylistAddition(id, name, added = added, already = items.size - added, couldNot = couldNot)
}
