package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.targets.SendPlan
import com.dewijones92.totum.data.targets.SendTo
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.request
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.SentTo
import com.dewijones92.totum.queue.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class SendToTarget(
    private val targets: TargetsRepository,
    private val queue: PlaybackQueue,
    private val controller: PlaybackController,
    private val operations: Operations,
    private val scope: CoroutineScope,
) {
    fun canSend(): Boolean = targets.available && queue.state.value.current != null

    fun send(targetId: String) {
        val snapshot = queue.state.value
        val plan = planFrom(snapshot)
        val label = targets.targetOf(targetId)?.label ?: targetId
        if (plan == null) {
            Diag.log("targets", "send to $label: nothing is playing from the queue, nothing to send")
            return
        }
        val sent = plan.toRemove.map { snapshot.entries[it].item }
        val state = targets.targets.value.firstOrNull { it.target.id == targetId }
        targets.soundOnly.beforePlaying(state, sent, sent.first(), run = null) { sendWhatPlaysNow(targetId, label) }
    }

    private fun planFrom(snapshot: QueueSnapshot): SendPlan? =
        SendTo.plan(snapshot, controller.state.value?.positionMs ?: 0)

    /** The phone played on while the person was asked, so the place is read again. */
    private fun sendWhatPlaysNow(targetId: String, label: String) {
        val snapshot = queue.state.value
        val plan = planFrom(snapshot)
            ?: return Diag.log("targets", "send to $label: nothing plays from the queue any more, nothing is sent")
        Diag.log(
            "targets",
            "send to $label: ${plan.items.size} item(s) from ${plan.startItemId} at ${plan.startAtMs}ms " +
                "group=${plan.groupTitle}; the phone pauses and lets them go once the target has them",
        )
        sendTo(targetId, label, plan, snapshot)
    }

    private fun sendTo(targetId: String, label: String, plan: SendPlan, snapshot: QueueSnapshot) {
        scope.launch {
            if (targets.leavesAsleep(targetId, plan.request(targets.requesterNow()))) return@launch
            operations.track("send:$targetId", OperationKind.SEND_TO_TARGET, label) {
                val waiting = targets.places?.whereADeviceStarts(plan.startItemId)
                val startAtMs = waiting ?: plan.startAtMs
                val from = targets.places?.originOf(plan.startItemId, startAtMs)
                val sent = plan.toRemove.map { snapshot.entries[it].item }
                val starting = StartingAt(MediaItemId(plan.startItemId), startAtMs)
                val request = plan.copy(startAtMs = startAtMs).request(targets.requesterNow())
                    .copy(places = targets.placesOf(sent, starting))
                when (val answer = targets.queue(targetId, request)) {
                    is HomeAnswer.No -> OperationEnd.Failed(answer.reason)
                    is HomeAnswer.Ok -> {
                        val state = answer.value.settled(targetId, label)
                        if (state?.playing != true) {
                            Diag.warn(
                                "targets",
                                "send to $label: it did not start (playing=${state?.playing}, " +
                                    "starting=${state?.starting}, problem=${state?.problem}); " +
                                    "the phone keeps its queue",
                            )
                            OperationEnd.Failed(state?.problem ?: "❌ It did not start")
                        } else {
                            controller.setPlaying(false)
                            val paused = controller.state.value?.takeIf { plan.holds(it.itemId.value) }
                            queue.edit(QueueEdit.Remove(plan.toRemove.map { snapshot.entries[it].item.item.id.value }))
                            Diag.log("targets", "send to $label: playing there; ${plan.toRemove.size} left the phone")
                            targets.select(targetId)
                            paused?.let { targets.pausedForADevice(it.itemId.value, it.positionMs, it.durationMs) }
                            targets.places?.starts?.sent(from, startAtMs, SentTo(targetId, label))
                            OperationEnd.Done(plan.items.size)
                        }
                    }
                }
            }
        }
    }

    private fun SendPlan.holds(id: String) = items.any { it.itemId == id }

    private suspend fun TargetState.settled(targetId: String, label: String): TargetState? {
        if (!starting) return this
        Diag.log("targets", "send to $label: it is still starting; the phone plays on until it is known to play there")
        return targets.awaitStart(targetId, label)
    }
}
