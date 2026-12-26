package com.dewijones92.totum.data.playlist.shared

import com.dewijones92.totum.common.youTubeWatchUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.canonicalItemId
import com.dewijones92.totum.domain.phoneFileForThePi
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** How an item is written for the other devices. No path of this device is in it. */
internal class SharedForm(val key: String, val item: JsonObject, val isAFileHere: Boolean)

/** Null for what no other device could show or play: a photo, or a file with no address of its own. */
internal fun PlayableItem.sharedForm(): SharedForm? {
    val isAFileHere = PhoneMediaIds.parse(item.id.value) != null
    val sent = if (isAFileHere) phoneFileForThePi()?.playable else withoutItsPath()
    if (sent == null) return null
    val body = SharedPlaylistJson.encodeToJsonElement(BackupItem.serializer(), sent.toBackup()).jsonObject
    return SharedForm(canonicalItemId(sent.item.id.value), body, isAFileHere)
}

private fun PlayableItem.withoutItsPath(): PlayableItem? = when (val how = handle) {
    is PlayHandle.LocalVideo -> youTubeWatchUrl(item.id.value)?.let { copy(handle = PlayHandle.Video(it)) }
    is PlayHandle.Podcast -> if (how.localPath == null) this else copy(handle = how.copy(localPath = null))
    is PlayHandle.Video, is PlayHandle.External -> this
}

/** Null for what only a newer version of the app can read. */
public fun JsonObject.toSharedPlayable(): PlayableItem? =
    runCatching { SharedPlaylistJson.decodeFromJsonElement(BackupItem.serializer(), this).toPlayable() }.getOrNull()
