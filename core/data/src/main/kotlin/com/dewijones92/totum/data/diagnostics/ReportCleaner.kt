package com.dewijones92.totum.data.diagnostics

import com.dewijones92.totum.common.ReportRedactor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Puts a crash or diagnostics report through the one redactor on its way out of the phone (ADR 159). Every field
 * stays, so a report reads as before; a picture's bytes are left as they are. The same report always gives the same
 * text, which a report sent in parts relies on.
 */
public class ReportCleaner(private val redactor: ReportRedactor) {

    public class Cleaned(public val text: String, public val changedValues: Int)

    public fun clean(report: String): Cleaned {
        val parsed = runCatching { Json.parseToJsonElement(report) }.getOrNull()
        if (parsed == null) {
            val text = redactor.redact(report)
            return Cleaned(text, if (text == report) 0 else 1)
        }
        val changed = Count()
        val text = clean(parsed, changed).toString()
        return Cleaned(text, changed.values)
    }

    private class Count(var values: Int = 0)

    private fun clean(element: JsonElement, changed: Count): JsonElement = when (element) {
        is JsonObject -> JsonObject(
            element.mapValues { (name, value) -> if (name == PICTURE_BYTES) value else clean(value, changed) },
        )
        is JsonArray -> JsonArray(element.map { clean(it, changed) })
        is JsonPrimitive -> cleanText(element, changed)
    }

    private fun cleanText(element: JsonPrimitive, changed: Count): JsonPrimitive {
        val text = redactor.redact(element.content)
        if (text == element.content) return element
        changed.values++
        return JsonPrimitive(text)
    }

    private companion object {
        const val PICTURE_BYTES = "base64"
    }
}
