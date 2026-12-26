package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.withTimeoutOrNull

enum class CastTrouble { FAILED, SAID_NOTHING, NOT_THERE, NOT_PICKED_UP, NOT_REACHED }

sealed interface CastStartEnd {
    val device: String

    data class Connected(override val device: String) : CastStartEnd

    data class LeftForAnother(override val device: String, val other: String) : CastStartEnd

    data class Problem(
        override val device: String,
        val routeId: String?,
        val trouble: CastTrouble,
        val inARow: Int,
        val atMs: Long,
        /** The whole message, where the one who tried knows more than that it failed. */
        val said: String? = null,
    ) : CastStartEnd
}

/** What is heard of a device that the playback service connects to. */
internal sealed interface Heard {
    data object Connected : Heard
    data class Missed(val said: String?) : Heard
    data object Newer : Heard
}

class CastStarts(private val nowMs: () -> Long) {

    private class Attempt(val device: String, val routeId: String?, val chosenAtMs: Long, val byRoute: Boolean = true) {
        var session: Any? = null
        var startingAtMs: Long? = null

        fun owns(other: Any, letGo: Any?): Boolean = session === other || (session == null && other !== letGo)
    }

    private class Failures(val count: Int, val lastAtMs: Long)

    private val connectedTo = MutableStateFlow<String?>(null)
    val device: StateFlow<String?> = connectedTo.asStateFlow()

    /** The name under which the connected TV was chosen: its session can have another one. */
    @Volatile
    var chosenAs: String? = null
        private set

    private val unsaid = MutableStateFlow<CastStartEnd.Problem?>(null)
    val toSay: StateFlow<CastStartEnd.Problem?> = unsaid.asStateFlow()

    private val ends = MutableSharedFlow<CastStartEnd>(extraBufferCapacity = ENDS_HELD)
    private val failures = mutableMapOf<String, Failures>()
    private var attempt: Attempt? = null
    private var letGoSession: Any? = null
    private var castSinceOpened = false

    @Volatile private var saidByTheOneWhoWaits: String? = null

    val underWay: Boolean
        @Synchronized get() = attempt != null

    @Synchronized
    fun chosen(device: String, routeId: String?) {
        val before = attempt
        val now = Attempt(device, routeId, nowMs())
        if (before != null && !before.byRoute && before.device in setOf(device, UNNAMED)) {
            now.session = before.session
            now.startingAtMs = before.startingAtMs
        } else {
            before?.session?.let { letGoSession = it }
            if (before != null && !before.device.equals(device, ignoreCase = true)) {
                Diag.log(TAG, "dewidebug $device was chosen while ${before.device} was still starting")
                ends.tryEmit(CastStartEnd.LeftForAnother(before.device, device))
            }
        }
        attempt = now
    }

    @Synchronized
    fun sessionStarting(session: Any, name: String?) {
        val now = nowMs()
        val mine = attempt ?: Attempt(name ?: UNNAMED, null, now, byRoute = false).also { attempt = it }
        mine.session = session
        mine.startingAtMs = now
    }

    @Synchronized
    fun connected(session: Any, name: String?) {
        val mine = attempt?.takeIf { it.owns(session, letGoSession) }
        val device = name ?: mine?.device ?: UNNAMED
        val before = failures.remove(mine?.device ?: device)
        if (before != null) {
            Diag.log(
                TAG,
                "dewidebug $device connected after ${before.count} failed start(s), the last one " +
                    "${nowMs() - before.lastAtMs}ms ago",
            )
        }
        if (mine != null) attempt = null
        castSinceOpened = true
        unsaid.value = null
        chosenAs = mine?.device ?: chosenAs.takeIf { connectedTo.value == device }
        connectedTo.value = device
        ends.tryEmit(CastStartEnd.Connected(mine?.device ?: device))
    }

    @Synchronized
    fun failed(session: Any, why: String) {
        val mine = attempt
        if (mine == null || !mine.owns(session, letGoSession)) {
            Diag.log(TAG, "dewidebug a start nobody waits for any more failed ($why); the one now=${mine?.device}")
            return
        }
        trouble(mine, CastTrouble.FAILED, why)
    }

    @Synchronized
    fun saidNothing(device: String) {
        val mine = attempt?.takeIf { it.device == device } ?: return
        trouble(mine, CastTrouble.SAID_NOTHING, "no session callback")
    }

    @Synchronized
    fun notPickedUp(name: String?, routeId: String?, why: String) {
        val device = name ?: connectedTo.value
        connectedTo.value = null
        if (!castSinceOpened || device == null) {
            Diag.log(TAG, "dewidebug an old cast to ${device ?: UNNAMED} was not picked up ($why); only logged")
            return
        }
        trouble(Attempt(device, routeId, nowMs()), CastTrouble.NOT_PICKED_UP, why)
    }

    @Synchronized
    fun ended() {
        connectedTo.value = null
    }

    @Synchronized
    fun pretend(name: String?) {
        chosenAs = null
        connectedTo.value = name
    }

    suspend fun connect(
        device: String,
        waitMs: Long,
        saysItself: Boolean = false,
        choose: suspend () -> Boolean,
    ): CastStartEnd {
        if (isOn(device)) return CastStartEnd.Connected(device)
        if (saysItself) saidByTheOneWhoWaits = device
        try {
            return withTimeoutOrNull(waitMs) {
                ends.onSubscription { if (!choose()) neverBegan(device, CastTrouble.NOT_THERE, "not on offer now") }
                    .first { it.answers(device) }
            } ?: neverBegan(device, CastTrouble.SAID_NOTHING, "not connected after ${waitMs}ms")
        } finally {
            if (saysItself) saidByTheOneWhoWaits = null
        }
    }

    /** For a device that is no Chromecast: [ask] connects and waits for what is heard of it. */
    internal suspend fun reach(device: String, ask: suspend () -> Heard): CastStartEnd {
        val mine = Attempt(device, null, nowMs())
        val heard = ask()
        return synchronized(this) {
            when (heard) {
                Heard.Newer -> CastStartEnd.LeftForAnother(device, "something newer")
                is Heard.Missed -> trouble(mine, CastTrouble.NOT_REACHED, heard.said ?: "no reason given", heard.said)
                Heard.Connected -> CastStartEnd.Connected(device).also {
                    failures.remove(device)
                    if (unsaid.value?.device == device) unsaid.value = null
                }
            }
        }
    }

    @Synchronized
    fun letGo(device: String, why: String) {
        val mine = attempt?.takeIf { it.device.equals(device, ignoreCase = true) }
        Diag.log(TAG, "dewidebug the start on $device is let go: $why [was under way=${mine != null}]")
        if (mine == null) return
        mine.session?.let { letGoSession = it }
        attempt = null
    }

    fun take(problem: CastStartEnd.Problem): Boolean {
        if (!unsaid.compareAndSet(problem, null)) return false
        val ageMs = nowMs() - problem.atMs
        if (ageMs <= WORTH_SAYING_MS) return true
        Diag.log(TAG, "dewidebug the failed start on ${problem.device} was ${ageMs}ms ago; not said any more")
        return false
    }

    @Synchronized
    private fun neverBegan(device: String, trouble: CastTrouble, why: String): CastStartEnd.Problem {
        val mine = attempt?.takeIf { it.device.equals(device, ignoreCase = true) }
        return trouble(mine ?: Attempt(device, null, nowMs()), trouble, why)
    }

    private fun trouble(
        mine: Attempt,
        trouble: CastTrouble,
        why: String,
        said: String? = null,
    ): CastStartEnd.Problem {
        val now = nowMs()
        val before = failures[mine.device]
        val problem = CastStartEnd.Problem(mine.device, mine.routeId, trouble, (before?.count ?: 0) + 1, now, said)
        failures[mine.device] = Failures(problem.inARow, now)
        if (attempt === mine) attempt = null
        Diag.warn(
            TAG,
            "dewidebug no cast on ${mine.device}: $trouble ($why) ${now - mine.chosenAtMs}ms after it was chosen and " +
                "${mine.startingAtMs?.let { "${now - it}ms after the session began to start" } ?: "with no session"} " +
                "[failed in a row=${problem.inARow}, the one before=${before?.let { "${now - it.lastAtMs}ms ago" }}]",
        )
        if (!mine.device.equals(saidByTheOneWhoWaits, ignoreCase = true)) unsaid.value = problem
        if (trouble != CastTrouble.NOT_REACHED) ends.tryEmit(problem)
        return problem
    }

    companion object {
        const val WAIT_MS = 20_000L
        const val WORTH_SAYING_MS = 120_000L
        private const val TAG = "cast"
        private const val UNNAMED = "the TV"
        private const val ENDS_HELD = 8
    }
}

/** Whether the connected TV is [device], by the name of its session or by the one it was chosen under. */
internal fun CastStarts.isOn(device: String): Boolean {
    val now = this.device.value ?: return false
    return now.equals(device, ignoreCase = true) || chosenAs.equals(device, ignoreCase = true)
}

private fun CastStartEnd.answers(asked: String): Boolean =
    device.equals(asked, ignoreCase = true) &&
        (this as? CastStartEnd.Problem)?.trouble != CastTrouble.NOT_PICKED_UP
