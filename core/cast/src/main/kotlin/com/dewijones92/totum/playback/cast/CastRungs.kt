package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.LinkCarries
import com.dewijones92.totum.domain.LinkRung
import com.dewijones92.totum.domain.PictureCeiling
import com.dewijones92.totum.domain.PictureLadder
import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.domain.VideoCodecFamily
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val MAX_PROBES = 6
private const val MAX_LOWER = 5
private const val LOWER_WAIT_MS = 4_000L

public class CastRungs(
    private val mediaId: String,
    private val onSent: (QualityLabel) -> Unit,
    private val onFetching: (Int) -> Unit,
) {

    @Volatile public var rungs: List<Pair<CastRung, StreamLayout>> = emptyList()
        private set

    @Volatile private var showable: List<CastRung> = emptyList()

    @Volatile private var held: PictureCeiling? = null

    @Volatile private var fetching = -1

    public fun choose(
        current: String,
        offered: List<CastRung>,
        screen: CastScreen?,
        ceiling: PictureCeiling? = null,
        probe: (CastRung) -> StreamLayout = { rung -> StreamLayouts.probe { span -> Upstream.bytes(rung.url, span) } },
    ): Boolean {
        val started = System.currentTimeMillis()
        held = ceiling
        showable = CastLadder.ranked(offered, screen, ceiling)
        val readable = mutableListOf<Pair<CastRung, StreamLayout>>()
        var probes = 0
        for (rung in showable.take(MAX_PROBES)) {
            val topHeight = readable.firstOrNull()?.first?.height
            if (topHeight != null && (rung.height < topHeight || rung.codec != null)) break
            probes++
            probeOne(rung, screen, probe)?.let(readable::add)
        }
        val best = readable.sortedWith(
            compareByDescending<Pair<CastRung, StreamLayout>> { it.first.height }
                .thenBy { screen?.preference(it.first.codec) ?: CastScreen.rank(it.first.codec) },
        ).firstOrNull()
        val lower = if (best != null && screen?.switchesPicture == true) lowerThan(best, screen, probe) else emptyList()
        rungs = listOfNotNull(best) + lower
        val flowing = offered.firstOrNull { it.url == current }?.label ?: "not in the offered list"
        Diag.log(
            "cast",
            "$mediaId: the TV gets ${best?.first?.label ?: "no picture from the offered ones"} " +
                (if (lower.isEmpty()) "only " else "and may go down to ${lower.joinToString { it.first.label }} ") +
                "[phone's stream $flowing, offered ${offered.size}, showable ${showable.size}, probed $probes in " +
                "${System.currentTimeMillis() - started}ms, ceiling=${ceiling?.text ?: "none"}]",
        )
        best?.first?.quality?.let(onSent)
        return best != null
    }

    private fun lowerThan(
        best: Pair<CastRung, StreamLayout>,
        screen: CastScreen,
        probe: (CastRung) -> StreamLayout,
    ): List<Pair<CastRung, StreamLayout>> {
        val family = VideoCodecFamily.of(best.first.codec)
        val wanted = showable
            .filter { it.height < best.first.height && VideoCodecFamily.of(it.codec) == family }
            .distinctBy { it.height }
            .take(MAX_LOWER)
        val started = System.currentTimeMillis()
        val looks = wanted.map { rung -> Callable { probeOne(rung, screen, probe) } }
        val found = PROBERS.invokeAll(looks, LOWER_WAIT_MS, TimeUnit.MILLISECONDS)
        val late = found.count { it.isCancelled }
        Diag.log(
            "cast",
            "$mediaId: ${wanted.size} lower picture(s) read side by side before the start in " +
                "${System.currentTimeMillis() - started}ms; $late not read in ${LOWER_WAIT_MS}ms and left out",
        )
        return found.filterNot { it.isCancelled }.mapNotNull { it.get() }
            .filter { (rung, layout) -> layout.container == best.second.container && rung.height < best.first.height }
            .distinctBy { it.first.height }
            .sortedByDescending { it.first.height }
    }

    private fun probeOne(
        rung: CastRung,
        screen: CastScreen?,
        probe: (CastRung) -> StreamLayout,
    ): Pair<CastRung, StreamLayout>? {
        val layout = runCatching { probe(rung) }
            .onFailure { Diag.warn("cast", "$mediaId: could not read ${rung.label} for the TV; left out", it) }
            .getOrNull() ?: return null
        val real = rung.copy(codec = layout.codecs, height = layout.height ?: rung.height)
        if (screen != null && !screen.canDecode(real.codec, real.height)) {
            Diag.log("cast", "$mediaId: ${rung.label} is really ${real.label}, which the TV cannot show; left out")
            return null
        }
        return real to layout
    }

    public val switches: Boolean get() = rungs.size > 1

    public fun changesByItself(): Boolean = switches.also {
        if (it) {
            Diag.log(
                "cast",
                "$mediaId: stalled, but this screen has every picture in hand and changes it without a new start; " +
                    "its own judge decides (see [screen])",
            )
        }
    }

    public fun nextCeiling(measuredKbps: Int? = null): PictureCeiling? {
        val sent = rungs.firstOrNull()?.first ?: return null
        val next = PictureLadder.stepDown(showable.map { it.rung }, sent.rung, held)
        if (next == null || measuredKbps == null) return next
        val under = next.admits(showable) { it.rung }.map { LinkRung(it.rung, LinkCarries.kbpsOf(it.url, it.height)) }
        val carried = LinkCarries.best(under, measuredKbps) ?: return next
        return PictureCeiling(carried.rung.height, next.fps)
    }

    public fun showableSummary(): String =
        showable.joinToString { rung -> rung.fps?.let { "${rung.label} @${it}fps" } ?: rung.label }.ifEmpty { "none" }

    public fun describe(): String? = rungs.takeIf { it.isNotEmpty() }?.joinToString(" | ") { it.second.describe() }

    public fun urlOf(index: Int): String? = rungs.getOrNull(index)?.first?.url

    public fun fetched(index: Int) {
        if (index == fetching) return
        val before = rungs.getOrNull(fetching)?.first
        val now = rungs.getOrNull(index)?.first ?: return
        fetching = index
        Diag.log("cast", "$mediaId: the TV is fetching ${now.label}${before?.let { " (was ${it.label})" } ?: ""}")
        onFetching(now.height)
    }

    private companion object {
        val PROBERS: ExecutorService = Executors.newCachedThreadPool { work ->
            Thread(work, "cast-rungs").apply { isDaemon = true }
        }
    }
}
