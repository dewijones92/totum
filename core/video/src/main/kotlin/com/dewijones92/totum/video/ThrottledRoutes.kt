package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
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

    fun servedBy(videoId: String?, route: Route, resolved: VideoResolver.Resolved): VideoResolver.Resolved {
        if (!videoId.isNullOrEmpty()) served(videoId, route, resolved.streamUrls())
        return resolved
    }

    @Synchronized
    fun holdsBlocked(videoId: String?, blocked: Set<Route>): Boolean {
        if (videoId == null || blocked.isEmpty()) return false
        absorb()
        return served[videoId]?.route in blocked
    }

    sealed interface SignedIn {
        data class Answer(val resolved: VideoResolver.Resolved?) : SignedIn

        data object GaveUp : SignedIn
    }

    class Ways(
        val signedIn: suspend () -> SignedIn,
        val extraction: suspend () -> VideoResolver.Resolved?,
        val rescue: suspend () -> VideoResolver.Resolved?,
        val sabrStalled: () -> Boolean,
    )

    suspend fun choose(id: String, asked: String, blocked: Set<Route>, ways: Ways): VideoResolver.Resolved? {
        val afterThrottle = blocked.isNotEmpty()
        if (afterThrottle) {
            Diag.log(
                "resolve",
                "dewidebug $id ($asked): routes not asked again for this item: " +
                    "${blocked.joinToString { it.label }} [${why(id)}]",
            )
        }
        if (Route.SIGNED_IN !in blocked) {
            val signedIn = ways.signedIn()
            if (signedIn is SignedIn.GaveUp) return null
            val answer = (signedIn as SignedIn.Answer).resolved
            if (answer != null) return chose(id, asked, Route.SIGNED_IN, answer, afterThrottle)
        }
        if (Route.EXTRACTION in blocked) return afterEveryUrlRoute(id, asked, ways)
        return ways.extraction()?.let { chose(id, asked, Route.EXTRACTION, it, afterThrottle) }
    }

    private fun chose(
        id: String,
        asked: String,
        route: Route,
        resolved: VideoResolver.Resolved,
        afterThrottle: Boolean,
    ): VideoResolver.Resolved {
        servedBy(id, route, resolved)
        if (afterThrottle) {
            Vitals.add("resolve.afterThrottle.${route.name.lowercase()}")
            Diag.log(
                "resolve",
                "dewidebug $id ($asked): route chosen after a throttle: ${route.label}, because ${why(id)}",
            )
            FirstUses.note(
                FirstUses.Feature.THROTTLE_ROUTE_CHANGED,
                "item=$id asked=$asked because ${why(id)}",
                "chose ${route.label}",
            )
        }
        return resolved
    }

    private suspend fun afterEveryUrlRoute(id: String, asked: String, ways: Ways): VideoResolver.Resolved? {
        ways.rescue()?.let { return chose(id, asked, Route.SABR, it, afterThrottle = true) }
        Vitals.add("resolve.afterThrottle.gaveUp")
        val sabr = if (ways.sabrStalled()) "stalled on it earlier this session" else "could not serve it"
        Diag.warn(
            "resolve",
            "dewidebug $id ($asked): giving up on this item for now: ${why(id)}; SABR $sabr; " +
                "a throttled route is tried again after ${REMEMBER_MS / MS_PER_MINUTE} minutes",
        )
        FirstUses.note(
            FirstUses.Feature.THROTTLE_GAVE_UP,
            "item=$id asked=$asked because ${why(id)}",
            "gave up for now; SABR $sabr",
        )
        return null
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
