package com.dewijones92.totum.ui.queue

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.ui.common.LocalSetPlayed

internal fun QueueSnapshot.idsIn(groupId: String): List<String> =
    entries.filter { it.group?.id == groupId }.map { it.item.item.id.value }

internal fun QueueSnapshot.giveGroup(groupId: String, offer: (String, List<MediaItem>) -> (() -> Unit)?) {
    val members = entries.filter { it.group?.id == groupId }
    offer(members.firstOrNull()?.group?.title ?: groupId, members.map { it.item.item })?.invoke()
}

@Composable
internal fun rememberStartGroupAgain(changes: QueueChanges): (String) -> Unit {
    val setPlayed = LocalSetPlayed.current
    val resources = LocalResources.current
    return { groupId ->
        val ids = changes.queue.now().idsIn(groupId)
        if (setPlayed == null) {
            Diag.warn("queue", "start again for group $groupId: nothing here can mark items unplayed")
        } else {
            ids.forEach { setPlayed(MediaItemId(it), false) }
            Diag.log("queue", "start again: ${ids.size} item(s) of group $groupId marked unplayed, positions cleared")
            changes.say(resources.getQuantityString(R.plurals.queue_group_started_again, ids.size, ids.size))
        }
    }
}

internal fun collapsedGroupOf(entry: QueueEntry, isCollapsed: (String) -> Boolean): QueueGroup? =
    entry.group?.takeIf { isCollapsed(it.id) }
