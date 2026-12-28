package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.LinkRung

public data class ScreenFlow(
    val load: Long,
    val positionMs: Long,
    val playing: Boolean,
    val buffering: Boolean,
    val aheadMs: Long,
    val goalMs: Long,
    val restIsHere: Boolean,
    val kbps: Int?,
    val height: Int?,
    val offered: List<LinkRung>,
    val stuck: Boolean = false,
    val hidden: Boolean = false,
) {
    val picture: LinkRung? get() = offered.firstOrNull { it.rung.height == height }

    val inShort: String
        get() = "at ${positionMs}ms, ${aheadMs}ms ahead of ${goalMs}ms, " +
            "link ${kbps?.let { "${it}kbps" } ?: "not measured"}, picture ${picture?.text ?: "unknown"}, " +
            "offered ${offered.joinToString { it.text }.ifEmpty { "one" }}${if (hidden) ", page not in view" else ""}"

    public companion object {
        private const val MAX_RUNGS = 12

        public fun of(query: Map<String, String>): ScreenFlow? {
            val ahead = query["ahead"]?.toLongOrNull() ?: return null
            return ScreenFlow(
                load = query["load"]?.toLongOrNull() ?: 0L,
                positionMs = query["pos"]?.toLongOrNull() ?: 0L,
                playing = query["playing"] == "1" && query["ended"] != "1",
                buffering = query["buffering"] == "1",
                aheadMs = ahead,
                goalMs = query["goal"]?.toLongOrNull() ?: 0L,
                restIsHere = query["rest"] == "1",
                kbps = query["kbps"]?.toIntOrNull()?.takeIf { it > 0 },
                height = query["height"]?.toIntOrNull(),
                offered = rungsIn(query["rungs"].orEmpty()),
                stuck = query["stuck"] == "1",
                hidden = query["hidden"] == "1",
            )
        }

        private fun rungsIn(said: String): List<LinkRung> = said.split(',').take(MAX_RUNGS).mapNotNull { rung ->
            val height = rung.substringBefore(':').toIntOrNull()?.takeIf { it > 0 }
            val kbps = rung.substringAfter(':', "").toIntOrNull()?.takeIf { it > 0 }
            if (height == null || kbps == null) null else LinkRung(height, kbps)
        }
    }
}
