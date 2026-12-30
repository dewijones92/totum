package com.dewijones92.totum.data.family

import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetState
import kotlinx.coroutines.sync.Mutex

/** What this phone last saw of one device, for as long as they share [secret]. */
internal class FamilySeen(val secret: String, private val elapsed: () -> Long) {
    val turn = Mutex()

    /** What was told before this can be from before they agreed, in words of another secret. */
    private val sinceMs = elapsed()

    @Volatile
    var refusesUs = false
        private set

    @Volatile
    var once = ""

    @Volatile
    var now: FamilyNow? = null
        private set

    @Volatile
    var rows: FamilyRows? = null

    @Volatile
    var heardAtMs: Long? = null

    @Volatile
    private var toldAtMs = 0L

    /** Whether what the device told at [toldAtMs] could be opened. */
    fun opened(opens: Boolean, toldAtMs: Long?) {
        if (opens || toldAtMs != null && toldAtMs >= sinceMs) refusesUs = !opens
    }

    /** The runs of the app there that ended. What comes from one of them is old, whatever it says. */
    private val runsBefore = ArrayDeque<String>()

    @Synchronized
    fun isOld(other: FamilyNow): Boolean {
        val held = now ?: return false
        return if (other.run == held.run) other.count < held.count else other.run in runsBefore
    }

    @Synchronized
    fun take(now: FamilyNow, toldAtMs: Long) {
        val ended = this.now?.run?.takeIf { it != now.run }
        if (ended != null) runsBefore += ended
        if (runsBefore.size > MOST_RUNS) runsBefore.removeFirst()
        this.now = now
        this.toldAtMs = toldAtMs
    }

    fun shownAs(target: Target): TargetState {
        val power = power()
        val now = now.takeUnless { refusesUs } ?: return TargetState(
            target,
            problem = if (refusesUs) REFUSES_US else null,
            power = power,
            switchedOnByHand = true,
            heardAgoMs = heardAgoMs(),
        )
        val playing = now.state.playing && power == TargetPower.ON
        val at = now.state.positionMs + if (playing) (elapsed() - toldAtMs).coerceAtLeast(0) else 0
        return now.state.copy(
            target = target,
            entries = if (now.tooLong) emptyList() else rows?.entries.orEmpty(),
            at = if (now.tooLong) -1 else now.state.at,
            problem = if (now.tooLong) TOO_LONG else now.state.problem,
            playing = playing,
            positionMs = now.state.durationMs?.let { at.coerceAtMost(it) } ?: at,
            power = power,
            switchedOnByHand = true,
            heardAgoMs = heardAgoMs(),
        )
    }

    fun heardAgoMs(): Long? = heardAtMs?.let { (elapsed() - it).coerceAtLeast(0) }

    private fun power(): TargetPower {
        val ago = heardAgoMs() ?: return TargetPower.ASLEEP
        return if (ago < AWAKE_WITHIN_MS) TargetPower.ON else TargetPower.ASLEEP
    }

    private companion object {
        /** A device that waits for orders while nobody looks says so every [FamilyWire.IDLE_LISTEN_MS]. */
        const val AWAKE_WITHIN_MS = FamilyWire.IDLE_LISTEN_MS + 15_000
        const val MOST_RUNS = 20
        const val REFUSES_US =
            "🔒 It does not take orders from this phone any more. Ask it again in 📱 My devices, or stop controlling it"
        const val TOO_LONG = "📦 Its list is too long to be shown here"
    }
}
