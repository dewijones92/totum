package com.dewijones92.totum.data.targets

import kotlinx.serialization.Serializable

@Serializable
public data class TargetStartTimes(
    val itemId: String,
    val sentAtMs: Long,
    val queuedMs: Long = 0,
    val linkMs: Long = 0,
    val sinkWaitMs: Long = 0,
    val resolveMs: Long = 0,
    val resolveWaitedMs: Long = 0,
    val loadMs: Long = 0,
    val totalMs: Long = 0,
    val firstPlaceMs: Long? = null,
) {
    public fun inWords(): String {
        val first = firstPlaceMs
        val start = if (first == null) {
            "no place heard after the load, ${totalMs}ms up to the load"
        } else {
            "playing ${totalMs + first}ms after the Pi was asked"
        }
        return "$start: queue=${queuedMs}ms link=${linkMs}ms (sinkWait=${sinkWaitMs}ms) resolve=${resolveMs}ms " +
            "(waited after the link=${resolveWaitedMs}ms) load=${loadMs}ms " +
            "firstPlace=${first?.let { "${it}ms" } ?: "none"}"
    }
}
