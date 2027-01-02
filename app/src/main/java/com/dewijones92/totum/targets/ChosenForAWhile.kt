package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.operations.OperationEnd
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A device that somebody else holds is chosen for a while only: ten minutes after the last order to it or the last look
 * at it, plays go to this phone again (ADR 344).
 */
internal class ChosenForAWhile(
    private val scope: CoroutineScope,
    private val elapsed: () -> Long,
    private val giveBack: () -> Unit,
) {
    private var usedAtMs: Long? = null
    private var waiting: Job? = null

    @Synchronized
    fun used() {
        usedAtMs = elapsed()
        waiting?.cancel()
        waiting = scope.launch {
            delay(FOR_MS)
            check()
        }
    }

    @Synchronized
    fun over() {
        usedAtMs = null
        waiting?.cancel()
    }

    /** Also asked at every play, for a sleeping phone does not count the minutes. */
    fun check() {
        val used = usedAtMs ?: return
        if (elapsed() - used < FOR_MS) return
        Diag.log("targets", "dewidebug not used for ten minutes, so plays go to this phone again")
        giveBack()
    }

    companion object {
        const val FOR_MS = 600_000L
    }
}

/** What came of sending to a device that somebody else holds. This phone never plays it instead. */
internal fun Redirected.endOnOwnDevice(answer: HomeAnswer<TargetState>): OperationEnd = when (answer) {
    is HomeAnswer.No -> OperationEnd.Failed("⚠️ $label: ${answer.reason.dropWhile { !it.isLetterOrDigit() }}")
    is HomeAnswer.Ok -> OperationEnd.Done(
        items.size,
        note = "🎮 A game is open on $label, so it waits there as the next item"
            .takeIf { answer.value.gameOpen && answer.value.through == null && !answer.value.playing },
    )
}
