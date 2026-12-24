package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag

/**
 * Keeps one build inside what the phone can spare (ADR 269): asked before every row, it clears the build's own rubbish,
 * then stands still, then stops the build.
 */
internal class BuildRoom(
    private val who: BuildFor,
    private val meter: BuildMeter,
    private val now: () -> Long,
    private val hold: (Long) -> Unit,
) {
    private var clearedAtMs: Long? = null
    private var stoodStill = 0
    private var stoodStillMs = 0L

    fun check(stillWanted: () -> Unit) {
        stillWanted()
        if (hasRoom()) return
        clearRubbishIfDue()
        if (!hasRoom()) holdStill(stillWanted)
    }

    /** Standing still can happen many times in one build, so the first is logged as it happens and the rest here. */
    fun tellInAll() {
        if (stoodStill > 1) {
            Diag.log("diagnostics", "dewidebug the state build stood still $stoodStill times, $stoodStillMs ms in all")
        }
    }

    private fun hasRoom(): Boolean = !hasGrownTooBig() && !isTooLow()

    private fun hasGrownTooBig(): Boolean = meter.grownBytes > MemoryRule.MOST_OF_OUR_OWN

    private fun isTooLow(): Boolean = meter.phone.availableBytes < MemoryRule.floor(who, meter.phone)

    /** Seldom, because a collection is work for the whole app. What is still too much after one is not rubbish. */
    private fun clearRubbishIfDue() {
        if (clearedAtMs?.let { now() - it in 0L until CLEAR_AGAIN_MS } == true) return
        val words = meter.clearRubbish()
        clearedAtMs = now()
        Diag.log("diagnostics", "dewidebug the state build cleared its rubbish at \"${meter.reached()}\": $words")
        if (hasGrownTooBig()) throw grewTooBig()
    }

    /** Keeps what has been read, because reading it all again would cost the phone more than waiting does. */
    private fun holdStill(stillWanted: () -> Unit) {
        var heldMs = 0L
        while (!hasRoom()) {
            stillWanted()
            if (heldMs >= MOST_HOLD_MS) throw if (isTooLow()) staysLow(heldMs) else grewTooBig()
            hold(LOOK_AGAIN_MS)
            heldMs += LOOK_AGAIN_MS
            meter.sample()
            if (hasGrownTooBig()) clearRubbishIfDue()
        }
        stoodStill++
        stoodStillMs += heldMs
        if (stoodStill == 1) {
            Diag.log(
                "diagnostics",
                "dewidebug the state build stood still for $heldMs ms at \"${meter.reached()}\" and goes on",
            )
        }
    }

    private fun grewTooBig() = BuildGrewTooBig("the state build had taken ${mb(meter.grownBytes)} MB of its own")

    private fun staysLow(heldMs: Long) = MemoryIsLow(
        "the phone had ${mb(meter.phone.availableBytes)} MB available, still under the " +
            "${mb(MemoryRule.floor(who, meter.phone))} MB a build for $who gives way at, after $heldMs ms",
    )

    private fun mb(bytes: Long): Long = bytes / MemoryRule.BYTES_PER_MB

    private companion object {
        const val CLEAR_AGAIN_MS = 5_000L
        const val MOST_HOLD_MS = 20_000L
        const val LOOK_AGAIN_MS = 100L
    }
}
