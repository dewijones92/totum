package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily

public interface RefusalStore {
    public fun load(): Map<String, Map<VideoCodecFamily, Long>>

    public fun save(refusals: Map<String, Map<VideoCodecFamily, Long>>)
}

public class CodecRefusals(
    private val store: RefusalStore? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {

    private val confirmed = store?.load().orEmpty().mapValues { it.value.toMutableMap() }.toMutableMap()
    private val tentative = mutableMapOf<String, MutableSet<VideoCodecFamily>>()

    init {
        if (confirmed.isNotEmpty()) Diag.log("cast", "dewidebug codec refusals remembered: ${describe(confirmed)}")
    }

    @Synchronized
    public fun refusedFor(model: String): Set<VideoCodecFamily> =
        stillRefused(key(model)) + tentative[key(model)].orEmpty()

    private fun stillRefused(key: String): Set<VideoCodecFamily> =
        confirmed[key].orEmpty().filterValues { now() - it < SendingMemory.FORGOTTEN_AFTER_MS }.keys

    @Synchronized
    public fun appliedTo(screen: CastScreen): CastScreen = screen.without(refusedFor(screen.model))

    @Synchronized
    public fun leavesSomethingAfter(screen: CastScreen, family: VideoCodecFamily): Boolean =
        family !in screen.without(refusedFor(screen.model) + family).codecs

    @Synchronized
    public fun tried(model: String, family: VideoCodecFamily) {
        tentative.getOrPut(key(model)) { mutableSetOf() } += family
        Diag.log(
            "cast",
            "dewidebug $model: ${family.name} is set aside for now; it is remembered only if the next codec plays",
        )
    }

    @Synchronized
    public fun worked(model: String, family: VideoCodecFamily) {
        if (tentative[key(model)]?.remove(family) != true) return
        confirmed.getOrPut(key(model)) { mutableMapOf() }[family] = now()
        store?.save(confirmed.mapValues { it.value.toMap() })
        Diag.log(
            "cast",
            "dewidebug $model: another codec played after ${family.name} would not start, " +
                "so ${family.name} is remembered as refused by this model",
        )
    }

    @Synchronized
    public fun forgetTentative() {
        tentative.clear()
    }

    private fun key(model: String): String = model.trim().lowercase()

    private fun describe(map: Map<String, Map<VideoCodecFamily, Long>>): String =
        map.entries.joinToString { (model, families) -> "$model=${families.keys.joinToString("+") { it.name }}" }
}
