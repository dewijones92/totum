package com.dewijones92.totum.data.pictures

public data class PictureNetwork(val online: Boolean, val metered: Boolean, val mobileAllowed: Boolean)

public data class PictureLimits(
    val lanes: Int = 2,
    val lanesOnMobileData: Int = 1,
    val nextOnMobileData: Int = 50,
    val freshForMs: Long = FRESH_HOURS * MINUTES_AN_HOUR * MINUTE_MS,
    val biggestBytes: Long = BIGGEST_MB * KIB * KIB,
    val biggestOnMobileDataBytes: Long = BIGGEST_ON_MOBILE_DATA_KB * KIB,
    val keepUnneededMs: Long = KEEP_UNNEEDED_MINUTES * MINUTE_MS,
    val stopAfterTroubles: Int = 3,
    val sayEveryMs: Long = SAY_EVERY_MINUTES * MINUTE_MS,
)

internal enum class PictureStanding(val words: String) {
    SAVED("saved"),
    READY("about to be fetched"),
    OFFLINE("wait for a connection"),
    WAITS_FOR_WIFI("wait for Wi-Fi"),
    TRIED_LATER("failed and are tried again later"),
    GONE("have a link that says the picture is gone, not asked again"),
    TOO_BIG("have a picture too big to save"),
    NO_ROOM("find no room left for pictures"),
    NO_LINK("have no picture link"),
}

internal class WantedPicture(val link: PictureLink) {
    var users: Int = 0
    var queuePlace: Int = Int.MAX_VALUE
    var newestMs: Long = 0L
    var nextUp: Int = Int.MAX_VALUE
}

internal class WantedPictures(needed: List<NeededPicture>) {
    val withoutLink: Int = needed.count { it.url == null }
    val items: Int = needed.size
    val inOrder: List<WantedPicture> = gather(needed)
    val keys: Set<PictureKey> = inOrder.mapTo(HashSet()) { it.link.key }
    val linkHashes: Set<String> = inOrder.mapTo(HashSet()) { it.link.linkHash }

    private fun gather(needed: List<NeededPicture>): List<WantedPicture> {
        val byKey = LinkedHashMap<PictureKey, WantedPicture>()
        needed.forEach { one ->
            val link = PictureLink(one.url ?: return@forEach)
            byKey.getOrPut(link.key) { WantedPicture(link) }.apply {
                users++
                queuePlace = minOf(queuePlace, one.queuePlace ?: Int.MAX_VALUE)
                newestMs = maxOf(newestMs, one.downloadedAtMs ?: 0L)
            }
        }
        return byKey.values
            .sortedWith(compareBy<WantedPicture> { it.queuePlace }.thenByDescending { it.newestMs })
            .onEachIndexed { index, wanted -> if (wanted.queuePlace != Int.MAX_VALUE) wanted.nextUp = index }
    }
}

internal class PictureJudge(
    private val store: SavedPictures,
    private val failures: PictureFailures,
    private val limits: PictureLimits,
    private val now: () -> Long,
) {
    fun standing(wanted: WantedPicture, network: PictureNetwork): PictureStanding {
        if (wanted.link.key in store) return PictureStanding.SAVED
        failures.of(wanted.link)?.takeIf { it.nextAtMs > now() }?.let { return standingOf(it.problem) }
        return when {
            !store.hasRoom -> PictureStanding.NO_ROOM
            !network.online -> PictureStanding.OFFLINE
            network.metered && !mayUseMobileData(wanted, network) -> PictureStanding.WAITS_FOR_WIFI
            else -> PictureStanding.READY
        }
    }

    private fun standingOf(problem: PictureProblem): PictureStanding = when (problem) {
        PictureProblem.GONE -> PictureStanding.GONE
        PictureProblem.TOO_BIG -> PictureStanding.TOO_BIG
        PictureProblem.WAITS_FOR_WIFI -> PictureStanding.WAITS_FOR_WIFI
        PictureProblem.NOT_A_PICTURE, PictureProblem.REFUSED, PictureProblem.LINK, PictureProblem.NOT_WRITTEN ->
            PictureStanding.TRIED_LATER
    }

    private fun mayUseMobileData(wanted: WantedPicture, network: PictureNetwork): Boolean =
        network.mobileAllowed &&
            (wanted.nextUp < limits.nextOnMobileData || now() - wanted.newestMs < limits.freshForMs)

    fun nextTryAt(wanted: WantedPictures): Long = wanted.inOrder
        .filter { it.link.key !in store }
        .mapNotNull { failures.of(it.link)?.nextAtMs }
        .filter { it > now() && it != PictureFailures.NEVER }
        .minOrNull() ?: PictureFailures.NEVER
}

private const val KIB = 1024L
private const val MINUTE_MS = 60_000L
private const val MINUTES_AN_HOUR = 60
private const val FRESH_HOURS = 24
private const val BIGGEST_MB = 8
private const val BIGGEST_ON_MOBILE_DATA_KB = 300
private const val KEEP_UNNEEDED_MINUTES = 10
private const val SAY_EVERY_MINUTES = 30
