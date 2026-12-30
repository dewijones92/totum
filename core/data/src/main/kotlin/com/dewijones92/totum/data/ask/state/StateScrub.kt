package com.dewijones92.totum.data.ask.state

import com.dewijones92.totum.common.ReportRedactor
import com.dewijones92.totum.domain.KaraokeIds
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

public object StateScrub {

    public data class Scrubbed(val element: JsonElement, val droppedKeys: Int, val redactedValues: Int)

    public fun clean(element: JsonElement, redactor: ReportRedactor = IDENTIFIERS): Scrubbed {
        val scrubber = StateScrubber(redactor)
        val cleaned = scrubber.clean(element)
        return Scrubbed(cleaned, scrubber.droppedKeys, scrubber.redactedValues)
    }

    public val IDENTIFIERS: ReportRedactor = ReportRedactor(keepIdentifiers = true)
}

/**
 * Cleans one piece of JSON after another and counts what it took out. Not for two threads at once.
 *
 * [times] is how often a string goes through the redactor: a state dump's own state has always gone through twice.
 */
internal class StateScrubber(
    private val redactor: ReportRedactor,
    private val times: Int = 1,
    private val first: (String) -> String = { it },
) {
    private val secretKeys = HashMap<String, Boolean>()
    private val names = HashMap<String, String>()

    var droppedKeys: Int = 0
        private set
    var redactedValues: Int = 0
        private set

    fun keeps(key: String): Boolean =
        !secretKeys.getOrPut(key) { ReportRedactor.isSecretKey(key) }.also { secret -> if (secret) droppedKeys++ }

    fun clean(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(
            LinkedHashMap<String, JsonElement>(element.size * 2).also { kept ->
                val row = if (KaraokeRow.isOne(element)) KaraokeRow.unnamed(element) else element
                if (row !== element) redactedValues++
                row.forEach { (key, value) -> if (keeps(key)) kept[freeName(key, kept)] = clean(value) }
            },
        )
        is JsonArray -> JsonArray(element.map(::clean))
        is JsonPrimitive -> if (element.isString) cleanText(element) else element
    }

    private fun freeName(key: String, taken: Map<String, JsonElement>): String {
        val name = names.getOrPut(key) { (1..times).fold(key) { text, _ -> redactor.redact(text) } }
        if (name != key) redactedValues++
        if (name !in taken) return name
        return generateSequence(2) { it + 1 }.map { "$name ($it)" }.first { it !in taken }
    }

    private fun cleanText(element: JsonPrimitive): JsonPrimitive {
        var text = first(element.content)
        var left = times
        while (left-- > 0) {
            val cleaned = redactor.redact(text)
            if (cleaned == text) break
            redactedValues++
            text = cleaned
        }
        return if (text == element.content) element else JsonPrimitive(text)
    }
}

/**
 * A row about a karaoke song says how the song was played and not which song it is (ADR 305). It is known by its id,
 * and keeps only the words that no song has of its own, so a field added later is left out too until it is listed here.
 */
private object KaraokeRow {
    private const val ITEM_ID = "itemId"
    private const val ID = "id"
    private val names = setOf("title", "label")
    private val ofNoSong = setOf(
        "kind", "playback", "contentKind", "playbackType", "sourceId", "queueGroup", "state",
        "durationText", "positionText", "addedAt", "publishedAt", "downloadedAt", "openedAt",
    )

    fun isOne(row: JsonObject): Boolean =
        listOf(ITEM_ID, ID).any { key -> KaraokeIds.isOne((row[key] as? JsonPrimitive)?.content.orEmpty()) }

    fun unnamed(row: JsonObject): JsonObject = JsonObject(
        buildMap {
            row.forEach { (key, value) ->
                val said = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                when {
                    said == null || key in ofNoSong -> put(key, value)
                    KaraokeIds.isOne(said) -> put(key, JsonPrimitive(KaraokeIds.UNNAMED_ID))
                    key in names -> put(key, JsonPrimitive(KaraokeIds.UNNAMED))
                    key == ID -> put(key, value)
                }
            }
        },
    )
}
