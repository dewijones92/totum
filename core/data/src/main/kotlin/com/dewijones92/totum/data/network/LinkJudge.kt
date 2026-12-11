package com.dewijones92.totum.data.network

public class LinkJudge(
    private val weakBelowKbps: Int = WEAK_BELOW_KBPS,
    private val goodAboveKbps: Int = GOOD_ABOVE_KBPS,
    private val troubleWindowMs: Long = TROUBLE_WINDOW_MS,
    private val troublesForWeak: Int = TROUBLES_FOR_WEAK,
    private val calmForMs: Long = CALM_FOR_MS,
) {
    public data class Verdict(val quality: LinkQuality, val why: String)

    private var held = LinkQuality.GOOD
    private var calmSinceMs: Long? = null
    private var wasOnline = true
    private val troubles = ArrayDeque<Pair<Long, LinkTrouble>>()

    @Synchronized
    public fun noteTrouble(trouble: LinkTrouble, nowMs: Long) {
        troubles.addLast(nowMs to trouble)
        prune(nowMs)
    }

    @Synchronized
    public fun judge(observation: LinkObservation, nowMs: Long): Verdict {
        if (wasOnline && !observation.online) troubles.addLast(nowMs to LinkTrouble.CONNECTION_LOST)
        wasOnline = observation.online
        prune(nowMs)
        val inputs = inputs(observation, nowMs)
        if (!observation.online) {
            calmSinceMs = null
            return Verdict(LinkQuality.NONE, "no usable connection $inputs")
        }
        val reasons = weakReasons(observation)
        if (reasons.isNotEmpty()) {
            calmSinceMs = null
            held = LinkQuality.WEAK
            return Verdict(LinkQuality.WEAK, "${reasons.joinToString("; ")} $inputs")
        }
        if (held != LinkQuality.WEAK) return Verdict(LinkQuality.GOOD, "no trouble $inputs")
        val lastTroubleAt = troubles.lastOrNull()?.first
        if (lastTroubleAt != null && nowMs - lastTroubleAt < calmForMs) {
            val ago = (nowMs - lastTroubleAt) / MS_PER_S
            val needed = calmForMs / MS_PER_S
            return Verdict(LinkQuality.WEAK, "still weak: a trouble was ${ago}s ago, ${needed}s of none needed $inputs")
        }
        val since = calmSinceMs ?: nowMs.also { calmSinceMs = it }
        if (nowMs - since < calmForMs) {
            val calm = "${(nowMs - since) / MS_PER_S}s of the ${calmForMs / MS_PER_S}s"
            return Verdict(LinkQuality.WEAK, "still weak: calm for $calm needed $inputs")
        }
        held = LinkQuality.GOOD
        calmSinceMs = null
        return Verdict(LinkQuality.GOOD, "calm for ${calmForMs / MS_PER_S}s $inputs")
    }

    private fun weakReasons(observation: LinkObservation): List<String> = buildList {
        val kbps = observation.downstreamKbps?.takeIf { it > 0 }
        val limit = if (held == LinkQuality.WEAK) goodAboveKbps else weakBelowKbps
        if (kbps != null && kbps < limit) add("the link estimate is $kbps kbps, under $limit kbps")
        if (troubles.size >= troublesForWeak) {
            add("${troubles.size} troubles in the last ${troubleWindowMs / MS_PER_S}s")
        }
    }

    private fun prune(nowMs: Long) {
        while (troubles.isNotEmpty() && nowMs - troubles.first().first > troubleWindowMs) troubles.removeFirst()
    }

    private fun inputs(observation: LinkObservation, nowMs: Long): String {
        val kinds = troubles.joinToString { it.second.name }
        return "[online=${observation.online} metered=${observation.metered} " +
            "linkKbps=${observation.downstreamKbps ?: "unknown"} troubles=${troubles.size} ($kinds) " +
            "held=$held at=$nowMs]"
    }

    public companion object {
        public const val WEAK_BELOW_KBPS: Int = 1_500
        public const val GOOD_ABOVE_KBPS: Int = 2_500
        public const val TROUBLE_WINDOW_MS: Long = 120_000L
        public const val TROUBLES_FOR_WEAK: Int = 2
        public const val CALM_FOR_MS: Long = 60_000L
        private const val MS_PER_S = 1_000L

        public fun linkIsFast(kbps: Int?): Boolean = kbps != null && kbps >= GOOD_ABOVE_KBPS
    }
}
