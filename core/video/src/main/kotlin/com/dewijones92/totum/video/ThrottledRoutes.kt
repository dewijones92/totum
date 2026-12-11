package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.ThrottleLedger
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.network.LinkJudge

internal class ThrottledRoutes(
    private val ledger: ThrottleLedger,
    private val linkKbps: () -> Int?,
    private val now: () -> Long,
) {
    enum class Route(val label: String) {
        SIGNED_IN("the signed-in TV client"),
        EXTRACTION("yt-dlp extraction"),
        SABR("SABR"),
    }

    private class Served(val route: Route, val keys: Set<String>)

    private class Mark(val route: Route, val client: String, val bytesPerSecond: Long, val atMs: Long)

    private val served = HashMap<String, Served>()
    private val marks = HashMap<String, MutableList<Mark>>()
    private var seenSeq = 0L

    @Synchronized
    fun served(videoId: String, route: Route, urls: List<String>) {
        served[videoId] = Served(route, urls.map(ThrottleLedger::keyOf).toSet())
    }

    @Synchronized
    fun servedRoute(videoId: String): Route? {
        absorb()
        return served[videoId]?.route
    }

    @Synchronized
    fun blocked(videoId: String): Set<Route> {
        absorb()
        val live = marks[videoId]?.filter { now() - it.atMs <= REMEMBER_MS }.orEmpty()
        if (live.isEmpty()) marks.remove(videoId) else marks[videoId] = live.toMutableList()
        return live.map { it.route }.toSet()
    }

    @Synchronized
    fun why(videoId: String): String = marks[videoId].orEmpty().joinToString("; ") {
        "${it.route.label} (c=${it.client}) was held to ~${it.bytesPerSecond / BYTES_PER_KB}KB/s " +
            "${(now() - it.atMs) / MS_PER_SECOND}s ago"
    }.ifEmpty { "nothing throttled" }

    private fun absorb() {
        for (throttle in ledger.since(seenSeq)) {
            seenSeq = maxOf(seenSeq, throttle.seq)
            val owner = served.entries.firstOrNull { throttle.key in it.value.keys }
            val kbps = linkKbps()
            when {
                owner == null -> Diag.log(
                    "resolve",
                    "dewidebug a throttle on c=${throttle.client} [${throttle.key}] matches no stream this resolver " +
                        "handed out, so no route is blamed",
                )
                !LinkJudge.linkIsFast(kbps) -> Diag.log(
                    "resolve",
                    "dewidebug a slow stream of ${owner.key} on c=${throttle.client} is not blamed on its route: " +
                        "the link estimate is ${kbps ?: "unknown"} kbps, under ${LinkJudge.GOOD_ABOVE_KBPS}",
                )
                else -> {
                    val route = owner.value.route
                    marks.getOrPut(owner.key) { mutableListOf() }
                        .add(Mark(route, throttle.client, throttle.bytesPerSecond, throttle.atMs))
                    Vitals.add("resolve.routesThrottled")
                    Diag.log(
                        "resolve",
                        "dewidebug ${owner.key}: ${route.label} (c=${throttle.client}) is throttled at " +
                            "~${throttle.bytesPerSecond / BYTES_PER_KB}KB/s while the link estimate is $kbps kbps; " +
                            "it will not be asked for this item again for ${REMEMBER_MS / MS_PER_MINUTE} minutes",
                    )
                }
            }
        }
    }

    companion object {
        const val REMEMBER_MS = 15L * 60_000L
        private const val MS_PER_SECOND = 1_000L
        private const val MS_PER_MINUTE = 60_000L
        private const val BYTES_PER_KB = 1024L
    }
}
