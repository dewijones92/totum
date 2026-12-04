package com.dewijones92.totum.data.download

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

internal class SalvagedRows<T>(val rows: List<T>, val dropped: List<Dropped>) {
    class Dropped(val index: Int, val reason: String)
}

internal fun <T> salvageRows(json: Json, serializer: KSerializer<T>, text: String): SalvagedRows<T> {
    val array = json.parseToJsonElement(text) as? JsonArray ?: throw IllegalArgumentException("not a JSON list")
    val rows = ArrayList<T>(array.size)
    val dropped = ArrayList<SalvagedRows.Dropped>()
    array.forEachIndexed { index, element ->
        try {
            rows += json.decodeFromJsonElement(serializer, element)
        } catch (failure: IllegalArgumentException) {
            val firstLine = failure.message.orEmpty().lineSequence().first().take(MAX_REASON)
            dropped += SalvagedRows.Dropped(index, "${failure.javaClass.simpleName}: $firstLine")
        }
    }
    return SalvagedRows(rows, dropped)
}

private const val MAX_REASON = 160
