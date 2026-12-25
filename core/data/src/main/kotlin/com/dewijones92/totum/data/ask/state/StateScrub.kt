package com.dewijones92.totum.data.ask.state

import com.dewijones92.totum.common.ReportRedactor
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
                element.forEach { (key, value) -> if (keeps(key)) kept[freeName(key, kept)] = clean(value) }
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
