package com.dewijones92.totum.innertube.music

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

internal object RadioChipParser {

    fun chips(root: JsonElement): RadioChips {
        val seeds = LinkedHashMap<String, RadioSeed>()
        root.firstObject("subHeaderChipCloud")?.collectEach("chipCloudChipRenderer") { chip ->
            val name = chip.str("uniqueId") ?: chip.obj("text").text()
            val seed = chip.stationSeed()
            if (name != null && seed != null) seeds.putIfAbsent(name, seed)
        }
        return RadioChips(
            all = seeds[ALL],
            popular = seeds[POPULAR],
            discover = seeds[DISCOVER],
            deepCuts = seeds[DEEP_CUTS],
            moods = seeds.filterKeys { it !in STATION_KINDS }.map { (name, seed) -> RadioMood(name, seed) },
        )
    }

    private fun JsonObject.stationSeed(): RadioSeed? {
        val endpoint = obj("navigationEndpoint")?.obj("queueUpdateCommand")?.obj("fetchContentsCommand")
            ?.obj("watchEndpoint") ?: return null
        return RadioSeed(endpoint.str("videoId"), endpoint.str("playlistId") ?: return null, endpoint.str("params"))
    }

    private const val ALL = "All"
    private const val POPULAR = "Popular"
    private const val DISCOVER = "Discover"
    private const val DEEP_CUTS = "Deep cuts"
    private val STATION_KINDS = setOf(ALL, POPULAR, DISCOVER, DEEP_CUTS)
}
