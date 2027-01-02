package com.dewijones92.totum.family

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.family.FamilyOutcome
import com.dewijones92.totum.data.family.FromAfar
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.launch

/**
 * When a change from afar is told: there and then, also over a locked film. Never in a kids' game: after it, only the
 * last change of what plays is told. [hear] and [scope] are of the same thread.
 */
internal class ToldFromAfar(
    private val gameOpen: StateFlow<Boolean>,
    scope: CoroutineScope,
    private val tell: (FromAfar) -> Unit,
) {
    private var afterTheGame: FromAfar? = null

    init {
        scope.launch {
            gameOpen.filterNot { it }.collect {
                afterTheGame?.let { change ->
                    Diag.log("family", "dewidebug the game is over: the last change of what plays is told now")
                    afterTheGame = null
                    tell(change)
                }
            }
        }
    }

    fun hear(what: FromAfar) {
        if (!gameOpen.value) return tell(what)
        val waits = what.changedWhatPlays
        if (waits) afterTheGame = what
        Diag.log("family", "dewidebug a game is open, so nothing is told now; told after it: $waits")
    }
}

private val FromAfar.changedWhatPlays: Boolean
    get() = when (this) {
        is FromAfar.LetGo -> false
        is FromAfar.Sent ->
            outcome == FamilyOutcome.DONE && (request.mode == QueueMode.PLAY || request.mode == QueueMode.REPLACE)
        is FromAfar.Controlled ->
            outcome == FamilyOutcome.DONE &&
                (control.action in CHANGE_WHAT_PLAYS || control.edit?.startsAnItem == true)
    }

private val CHANGE_WHAT_PLAYS = setOf(
    TargetAction.PLAY,
    TargetAction.PAUSE,
    TargetAction.STOP,
    TargetAction.NEXT,
    TargetAction.PREVIOUS,
    TargetAction.JUMP,
)
