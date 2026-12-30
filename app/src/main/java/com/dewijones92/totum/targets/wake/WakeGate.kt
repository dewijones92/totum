package com.dewijones92.totum.targets.wake

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/** What somebody asked for, that a sleeping device would have to come on for. */
sealed interface WakeReason {
    /** It was only picked. */
    data object Picked : WakeReason

    data class Plays(val title: String?) : WakeReason
}

enum class WakeAnswer { WAKE, ONLY_OPEN, CANCEL }

/** One question at a time, about [device], which is the TV itself also when it was a stick on it that was chosen. */
class WakeQuestion internal constructor(
    val device: String,
    val reason: WakeReason,
    /** Null when it cannot be told where this phone is. */
    val atHome: Boolean?,
) {
    internal val answered = CompletableDeferred<WakeAnswer?>()
}

sealed interface WakeVerdict {
    data class Wake(val fromAway: Boolean) : WakeVerdict

    data object OnlyOpen : WakeVerdict

    data object Cancelled : WakeVerdict

    /** Nobody was asked, or a newer question took its place. */
    data object NotAsked : WakeVerdict
}

/** What is told when nobody is asked. */
interface WakeWords {
    fun nobodyToAsk(device: String): String

    fun notWithAChild(device: String): String
}

/**
 * Whether a sleeping device may be woken. A phone that is surely at home wakes it at once, and any other phone asks,
 * because whoever holds it does not see what comes on (ADR 359).
 */
class WakeGate(
    private val onHomeLan: suspend () -> Boolean? = { true },
    private val childHasIt: () -> Boolean = { false },
    private val words: WakeWords? = null,
    private val tell: (String) -> Unit = {},
    private val nowMs: () -> Long = { System.nanoTime() / NANOS_PER_MS },
) {
    private class Allowed(val fromAway: Boolean, val untilMs: Long)

    private val asking = MutableStateFlow<WakeQuestion?>(null)
    val question: StateFlow<WakeQuestion?> = asking.asStateFlow()

    private val allowed = ConcurrentHashMap<String, Allowed>()

    suspend fun mayWake(id: String, device: String, reason: WakeReason): WakeVerdict {
        allowed[id]?.takeIf { nowMs() < it.untilMs }?.let { return WakeVerdict.Wake(it.fromAway) }
        val atHome = onHomeLan()
        val verdict = when {
            atHome == true -> WakeVerdict.Wake(fromAway = false)
            childHasIt() -> untold("a child has the phone") { it.notWithAChild(device) }
            !somebodyCanAnswer() -> untold("no page of the app can ask") { it.nobodyToAsk(device) }
            else -> asked(WakeQuestion(device, reason, atHome))
        }
        Diag.log(TAG, "$id is asleep; at home=${atHome ?: "not known"}, for ${reason.kind}: $verdict")
        if (verdict is WakeVerdict.Wake) allowed[id] = Allowed(verdict.fromAway, nowMs() + ONE_YES_COUNTS_FOR_MS)
        return verdict
    }

    fun answer(question: WakeQuestion, answer: WakeAnswer) {
        question.answered.complete(answer)
        asking.compareAndSet(question, null)
    }

    /** After a switch off the next start asks again. */
    fun forget(id: String) {
        allowed.remove(id)
    }

    /** A page that is just opening gets a moment: a shortcut plays before the first page is drawn. */
    private suspend fun somebodyCanAnswer(): Boolean =
        withTimeoutOrNull(PAGE_OPENS_WITHIN_MS) { asking.subscriptionCount.first { it > 0 } } != null

    private fun untold(why: String, line: (WakeWords) -> String): WakeVerdict {
        Diag.log(TAG, "nobody is asked, and nothing is woken: $why")
        words?.let { tell(line(it)) }
        return WakeVerdict.NotAsked
    }

    private suspend fun asked(question: WakeQuestion): WakeVerdict {
        val before = asking.value
        asking.value = question
        before?.answered?.complete(null)
        val answer = try {
            withTimeoutOrNull(ASKED_FOR_AT_MOST_MS) { question.answered.await() }
        } finally {
            asking.compareAndSet(question, null)
        }
        return when (answer) {
            WakeAnswer.WAKE -> WakeVerdict.Wake(fromAway = true)
            WakeAnswer.ONLY_OPEN -> WakeVerdict.OnlyOpen
            WakeAnswer.CANCEL -> WakeVerdict.Cancelled
            null -> WakeVerdict.NotAsked
        }
    }

    private val WakeReason.kind: String
        get() = when (this) {
            WakeReason.Picked -> "a pick"
            is WakeReason.Plays -> "a play"
        }

    companion object {
        const val ONE_YES_COUNTS_FOR_MS: Long = 60_000L
        const val ASKED_FOR_AT_MOST_MS: Long = 5 * 60_000L
        const val PAGE_OPENS_WITHIN_MS: Long = 3_000L
        private const val NANOS_PER_MS = 1_000_000L
        private const val TAG = "wake"
    }
}
