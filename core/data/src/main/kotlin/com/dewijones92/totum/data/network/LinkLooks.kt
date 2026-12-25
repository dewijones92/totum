package com.dewijones92.totum.data.network

import com.dewijones92.totum.common.Vitals

/**
 * One look at the connection. Everything in the answer is about the one network [active] named, and a network that is
 * gone before [observe] can describe it is no connection at all, never half of an answer.
 */
public fun <N : Any> lookAtTheLink(active: () -> N?, observe: (N) -> LinkObservation?): LinkObservation {
    Vitals.add(LINK_LOOKS)
    return active()?.let(observe) ?: LinkObservation.NO_LINK
}

/** How often the app has asked the system about the connection, for a report. [aliveMs] is how long the app has run. */
public fun linkLooksSoFar(aliveMs: Long): String {
    val looks = Vitals.snapshot()[LINK_LOOKS]?.toLongOrNull() ?: 0L
    val anHour = looks * MS_PER_HOUR / aliveMs.coerceAtLeast(1)
    return "📶 $looks looks in ${aliveMs / MS_PER_MINUTE} min, $anHour an hour"
}

private const val LINK_LOOKS = "network.looks"
private const val MS_PER_MINUTE = 60_000L
private const val MS_PER_HOUR = 60 * MS_PER_MINUTE
