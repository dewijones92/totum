package com.dewijones92.totum.family

import android.content.res.Resources
import com.dewijones92.totum.R
import com.dewijones92.totum.data.family.FamilyOutcome
import com.dewijones92.totum.data.family.FromAfar
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.tell.Teller

/** What whoever holds this device is told when a phone changed something. Nothing, where nothing changed. */
internal fun FromAfar.words(resources: Resources): String? = when (this) {
    is FromAfar.LetGo -> resources.getString(R.string.family_told_let_go, phone)
    is FromAfar.Sent -> if (outcome.changedSomething) {
        resources.getQuantityString(R.plurals.family_told_sent, items, items, phone)
    } else {
        null
    }
    is FromAfar.Controlled -> if (outcome.changedSomething) resources.getString(control.action.told(), phone) else null
}

private val FamilyOutcome.changedSomething: Boolean
    get() = this == FamilyOutcome.DONE || this == FamilyOutcome.WAITS_FOR_THE_GAME

private fun TargetAction.told(): Int = when (this) {
    TargetAction.PLAY -> R.string.family_told_play
    TargetAction.PAUSE, TargetAction.STOP -> R.string.family_told_pause
    TargetAction.NEXT -> R.string.family_told_next
    TargetAction.PREVIOUS -> R.string.family_told_previous
    TargetAction.JUMP -> R.string.family_told_chose
    TargetAction.SEEK -> R.string.family_told_seek
    else -> R.string.family_told_queue
}

internal fun Teller.tellFromAfar(what: FromAfar, resources: Resources) {
    what.words(resources)?.let { tell(Message.Plain(it, tag = "from-afar", about = "from-afar")) }
}
