package com.dewijones92.totum.kids

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
public data class Held(val levels: Map<String, Step> = emptyMap(), val sizes: Map<Movement, Step> = emptyMap()) {
    public companion object {
        private val json = Json { ignoreUnknownKeys = true }

        public fun encode(held: Held): String = json.encodeToString(serializer(), held)

        public fun decode(text: String): Held = json.decodeFromString(serializer(), text)
    }
}

public fun Progress.held(): Held = Held(
    levels = levels.filterValues(Level::held).mapValues { it.value.step },
    sizes = sizes.filterValues(Size::held).mapValues { it.value.step },
)

public fun Progress.holding(kept: Held, languages: Set<Language>): Progress {
    val free = levels.mapValues { it.value.copy(held = false) }
    val pinned = kept.levels.mapValues { (key, step) -> (levels[key] ?: Level()).at(step).copy(held = true) }
    val movable = copy(levels = free + pinned, sizes = sizes.mapValues { it.value.copy(held = false) })
    return kept.sizes.entries.fold(movable) { all, (movement, step) ->
        all.resize(movement, step, languages).holdSize(movement, held = true, languages)
    }
}
