package com.dewijones92.totum.data.diagnostics

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.ReportRedactor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Puts a crash or diagnostics report through the one redactor on its way out of the phone (ADR 159). Every field
 * stays, so a report reads as before; a picture's bytes are left as they are.
 *
 * It always gives a report to send, and never a value that was not checked: one the redactor fails on is replaced by
 * words that say so. A report that cannot be read at all is replaced whole.
 */
public class ReportCleaner(private val redact: (String) -> String) {

    public constructor(redactor: ReportRedactor) : this(redactor::redact)

    public class Cleaned(public val text: String, public val changedValues: Int, public val uncheckedValues: Int = 0)

    public fun clean(report: String): Cleaned = runCatching { cleanAll(report) }.getOrElse { error ->
        Diag.warn(TAG, "dewidebug a report could not be checked (${sizeAndWhy(report, error)}); only that is sent")
        val instead = JsonObject(
            mapOf("kind" to JsonPrimitive("unchecked"), "note" to JsonPrimitive(notChecked(report, error))),
        )
        Cleaned(instead.toString(), changedValues = 0, uncheckedValues = 1)
    }

    private fun cleanAll(report: String): Cleaned {
        val parsed = runCatching { Json.parseToJsonElement(report) }.getOrNull()
        if (parsed == null) {
            val text = redact(report)
            return Cleaned(text, if (text == report) 0 else 1)
        }
        val tally = Tally()
        val text = clean(parsed, "report", tally).toString()
        if (tally.unchecked.isNotEmpty()) {
            Diag.warn(
                TAG,
                "dewidebug ${tally.unchecked.size} value(s) of a report could not be checked and were left out: " +
                    tally.unchecked.take(MOST_NAMED).joinToString(),
            )
        }
        return Cleaned(text, tally.changed, tally.unchecked.size)
    }

    private class Tally {
        var changed = 0
        val unchecked = mutableListOf<String>()
    }

    private fun clean(element: JsonElement, name: String, tally: Tally): JsonElement = when (element) {
        is JsonObject -> JsonObject(
            element.mapValues { (key, value) -> if (key == PICTURE_BYTES) value else clean(value, key, tally) },
        )
        is JsonArray -> JsonArray(element.map { clean(it, name, tally) })
        is JsonPrimitive -> cleanText(element, name, tally)
    }

    private fun cleanText(element: JsonPrimitive, name: String, tally: Tally): JsonPrimitive {
        val given = element.content
        val text = runCatching { redact(given) }.getOrElse { error ->
            tally.unchecked += "$name (${sizeAndWhy(given, error)})"
            return JsonPrimitive(notChecked(given, error))
        }
        if (text == given) return element
        tally.changed++
        return JsonPrimitive(text)
    }

    private fun notChecked(given: String, error: Throwable): String =
        "⚠️ left out: it could not be checked (${sizeAndWhy(given, error)})"

    /** The kind of failure and not its message, which can quote the text. */
    private fun sizeAndWhy(given: String, error: Throwable): String =
        "${given.length} characters, ${error.javaClass.simpleName}"

    private companion object {
        const val TAG = "diagnostics"
        const val PICTURE_BYTES = "base64"
        const val MOST_NAMED = 10
    }
}
