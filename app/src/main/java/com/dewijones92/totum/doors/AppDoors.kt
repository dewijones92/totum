package com.dewijones92.totum.doors

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class Asker(val app: String, val name: String?)

data class KnockNote(val atMs: Long, val door: AppDoor, val asker: Asker?, val refusal: Refusal?) {
    val answered: Boolean get() = refusal == null
}

class AppDoors(
    private val container: AppContainer,
    val switches: DoorSwitches,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val keeper = DoorKeeper(SystemClock::elapsedRealtime)
    private val notes = MutableStateFlow<List<KnockNote>>(emptyList())

    val lately: StateFlow<List<KnockNote>> = notes.asStateFlow()

    val diagnostics: Map<String, String>
        get() = mapOf(
            "doors.switches" to switches.choices.value.toString(),
            "doors.lately" to notes.value.joinToString(" | ") {
                "${it.door} by ${it.asker?.app ?: "an app without a name"} refused=${it.refusal} at ${it.atMs}"
            }.ifEmpty { "none in this run" },
            "doors.dropped" to keeper.droppedSoFar.toString(),
        )

    fun answer(context: Context, intent: Intent, whoAsks: () -> Asker?) {
        val door = AppDoor.knockedOn(intent.action, Letter.linkOf(intent))
        val away = keeper.turnsAway(
            door,
            intent.component?.className,
            container.kidLock.locked.value,
            switches.choices.value,
        )
        if (away == TurnedAway.DROPPED) return
        val asker = whoAsks()
        if (door == null) {
            Diag.warn(DoorKeeper.TAG, "dewidebug a knock on no door at all, from ${asker?.app}; ignored")
            return
        }
        val answer = if (away == null) {
            understand(context, door, Letter.from(intent), asker)
        } else {
            refuse(context, away)
        }
        notes.update { (listOf(KnockNote(nowMs(), door, asker, answer.refusal)) + it).take(KEPT) }
        Diag.log(
            DoorKeeper.TAG,
            "dewidebug knock on $door (${door.level}) by ${asker?.app ?: "an app without a name"}: ${answer.note}",
        )
    }

    private fun refuse(context: Context, why: TurnedAway): Answer {
        why.words?.let { container.teller.failed(context.getString(it), DoorKeeper.TAG) }
        return Answer("refused, ${why.note}", why)
    }

    private fun understand(context: Context, door: AppDoor, letter: Letter, asker: Asker?): Answer =
        when (val read = door.read(letter)) {
            is Read.Understood -> DoorActs(context, container, switches, asker).act(read.knock)
            is Read.NotUnderstood -> {
                container.teller.failed(context.getString(read.wrong.words), DoorKeeper.TAG)
                Answer("refused, its ${read.wrong} is wrong", read.wrong)
            }
            Read.Elsewhere -> Answer("not answered here", TurnedAway.WRONG_ENTRANCE)
        }

    private companion object {
        const val KEPT = 20
    }
}

data class Answer(val note: String, val refusal: Refusal? = null)

internal fun Context.nameOf(asker: Asker?): String = asker?.name ?: getString(R.string.door_some_app)
