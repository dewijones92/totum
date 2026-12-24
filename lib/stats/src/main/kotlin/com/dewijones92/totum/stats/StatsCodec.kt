package com.dewijones92.totum.stats

import kotlinx.serialization.json.Json

public object StatsCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        classDiscriminator = "type"
        encodeDefaults = false
    }

    public fun line(event: StatEvent): String = json.encodeToString(StatEvent.serializer(), event)

    public fun read(lines: Sequence<String>): Decoded {
        val events = mutableListOf<StatEvent>()
        val counted = each(lines) { events += it }
        return Decoded(events, counted.unreadable)
    }

    /** Hands over one event at a time and keeps none. A line of a type in [passOver] is counted but not decoded. */
    public fun each(
        lines: Sequence<String>,
        passOver: Set<String> = emptySet(),
        take: (StatEvent) -> Unit,
    ): Counted {
        val starts = passOver.map { "{\"type\":\"$it\"" }
        var read = 0
        var passedOver = 0
        var bad = 0
        lines.filter { it.isNotBlank() }.forEach { line ->
            if (starts.any(line::startsWith)) {
                passedOver++
                return@forEach
            }
            val event = runCatching { json.decodeFromString(StatEvent.serializer(), line) }.getOrNull()
            if (event == null) {
                bad++
            } else {
                read++
                take(event)
            }
        }
        return Counted(read, passedOver, bad)
    }

    public data class Decoded(val events: List<StatEvent>, val unreadable: Int)

    public data class Counted(val read: Int, val passedOver: Int, val unreadable: Int)
}
