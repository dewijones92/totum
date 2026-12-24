package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

class DeviceEdited internal constructor(
    val deviceId: String,
    val before: QueueSnapshot,
    val after: QueueSnapshot,
    internal val edit: QueueEdit,
) {
    @Volatile
    internal var revision: Long? = null

    val changed: Boolean get() = before.entries != after.entries || before.currentIndex != after.currentIndex
}

class DeviceQueueEdits internal constructor(
    private val scope: CoroutineScope,
    private val shown: () -> List<TargetState>,
    private val send: suspend (String, TargetControl) -> HomeAnswer<TargetState>,
    private val settled: suspend (String, QueueEdit, HomeAnswer<TargetState>) -> Unit,
    private val changed: () -> Unit,
    private val nowMs: () -> Long,
) {
    @Volatile
    private var piVersion = 0
    private val pending = LinkedHashSet<EditOverlay>()
    private val lanes = ConcurrentHashMap<String, Mutex>()

    internal fun piUnderstands(version: Int) {
        if (version == piVersion) return
        Diag.log("queue", "dewidebug the home server takes queue edits of version $version (was $piVersion)")
        piVersion = version
    }

    fun can(edit: QueueEdit): Boolean = piVersion >= QueueEdit.VERSION || !edit.needsANewerPi()

    val takesEveryEdit: Boolean get() = piVersion >= QueueEdit.VERSION

    fun edit(id: String, edit: QueueEdit): DeviceEdited? {
        val overlay = overlayOf(id, edit) ?: return null
        val edited = DeviceEdited(id, overlay.before, overlay.after, edit)
        if (overlay.changesNothing) {
            Diag.log("queue", "${edit.summary} on $id: nothing would change, so nothing is sent")
            return edited
        }
        val control = if (takesEveryEdit) {
            TargetControl(TargetAction.EDIT, edit = edit, playingId = overlay.before.playingId())
        } else {
            overlay.forAnOlderPi()
        }
        if (control == null) {
            Diag.warn("queue", "dewidebug ${edit.summary} on $id not sent: the home server is too old for it")
            return null
        }
        run(overlay, edited) { control }
        return edited
    }

    fun undo(edited: DeviceEdited) {
        val back = edited.goesBackBy()
        if (back is QueueEdit.PutBack) {
            edit(edited.deviceId, back)
            return
        }
        val overlay = overlayOf(edited.deviceId, back) ?: return
        run(overlay, edited = null) {
            when {
                takesEveryEdit && edited.revision != null ->
                    TargetControl(TargetAction.UNDO, revision = edited.revision)
                takesEveryEdit -> null
                else -> TargetControl(TargetAction.RESTORE_ORDER, itemIds = overlay.order)
            }
        }
    }

    internal fun over(states: List<TargetState>): List<TargetState> {
        val laid = synchronized(pending) { pending.toList() }
        if (laid.isEmpty()) return states
        return states.map { state ->
            laid.filter { it.id == state.target.id }.fold(state) { shown, overlay -> overlay.over(shown) }
        }
    }

    private fun overlayOf(id: String, edit: QueueEdit): EditOverlay? {
        val seen = shown().firstOrNull { it.target.id == id }
        if (seen == null) Diag.warn("queue", "${edit.summary}: $id is not a device this phone knows, nothing sent")
        return seen?.let { EditOverlay(edit, it) }
    }

    private fun run(overlay: EditOverlay, edited: DeviceEdited?, control: () -> TargetControl?) {
        val waiting = synchronized(pending) {
            pending += overlay
            pending.size
        }
        changed()
        val began = nowMs()
        Diag.log(
            "queue",
            "dewidebug ${overlay.edit.summary} on ${overlay.id}: shown at once, now sending " +
                "[size ${overlay.before.entries.size} -> ${overlay.after.entries.size} " +
                "at ${overlay.before.currentIndex} -> ${overlay.after.currentIndex} edits waiting=$waiting " +
                "piVersion=$piVersion]",
        )
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                lanes.computeIfAbsent(overlay.id) { Mutex() }.withLock { deliver(overlay, edited, control(), began) }
            } finally {
                synchronized(pending) { pending -= overlay }
                changed()
            }
        }
    }

    private suspend fun deliver(
        overlay: EditOverlay,
        edited: DeviceEdited?,
        control: TargetControl?,
        began: Long,
    ) {
        if (control == null) {
            Diag.warn(
                "queue",
                "dewidebug the undo by \"${overlay.edit.summary}\" on ${overlay.id} is not sent: " +
                    "the edit it takes back was never made there",
            )
            return
        }
        val answer = send(overlay.id, control)
        if (answer is HomeAnswer.Ok) edited?.revision = answer.value.revision
        Diag.log(
            "queue",
            "dewidebug ${overlay.edit.summary} on ${overlay.id} sent as ${control.action}: " +
                "${if (answer is HomeAnswer.Ok) "done" else "refused, so what was shown is taken back"} " +
                "after ${nowMs() - began}ms [${answer.described(overlay)}]",
        )
        settled(overlay.id, overlay.edit, answer)
    }

    private fun HomeAnswer<TargetState>.described(overlay: EditOverlay): String = when (this) {
        is HomeAnswer.Ok -> "revision=${value.revision} at=${value.at} sameOrderAsShown=" +
            "${value.entries.map { it.item.itemId } == overlay.order}"
        is HomeAnswer.No -> "http=$httpCode reason=$reason"
    }
}

private fun QueueEdit.needsANewerPi(): Boolean =
    startsAnItem || this is QueueEdit.ShuffleTogether || this is QueueEdit.PutBack

private fun EditOverlay.forAnOlderPi(): TargetControl? = when {
    edit.needsANewerPi() || regroups -> null
    edit is QueueEdit.Clear -> TargetControl(TargetAction.REMOVE, itemIds = removed, stopIfCurrent = true)
    removed.isNotEmpty() -> TargetControl(TargetAction.REMOVE, itemIds = removed)
    else -> TargetControl(TargetAction.RESTORE_ORDER, itemIds = order)
}

private fun DeviceEdited.goesBackBy(): QueueEdit {
    val only = (edit as? QueueEdit.Remove)?.ids?.singleOrNull()
    val at = before.entries.indexOfFirst { it.item.item.id.value == only }
    val row = before.entries.getOrNull(at)
        ?: return QueueEdit.SetOrder(before.entries.map { it.item.item.id.value })
    return QueueEdit.PutBack(row.item.toBackup(), at, row.group?.id, row.group?.title, row.addedAt?.toEpochMilli())
}

private fun QueueSnapshot.playingId(): String? = current?.item?.item?.id?.value
