package com.dewijones92.totum.ytdlp.bridge

import com.dewijones92.totum.common.Diag
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * yt-dlp's own account of anything it lost on the way, in the one place every engine passes through.
 *
 * Its own file because `BridgeJson.kt` is at detekt's function limit, and because both the extraction
 * and the download contracts carry these: a second inline copy of the rule is the duplication this
 * whole change was about removing. The reporting lived in `ChaquopyYtDlpEngine` — one of two engines —
 * so the desktop engine, which runs the same bridge script through the same parser, carried the notes
 * in its JSON and dropped them.
 */
internal fun JsonObject.notes(): List<String> =
    (this["notes"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()

/**
 * Warned rather than logged, because a missing JavaScript runtime or an abandoned client is the
 * difference between a stream that plays to the end and one that stops a megabyte in. Silent when
 * there is nothing to say, so the line means something when it appears.
 *
 * [what] names the operation, because "n challenge solving failed" is a different problem when a
 * DOWNLOAD reports it than when a resolve does.
 */
internal fun reportSteps(what: String, obj: JsonObject) {
    val steps = obj["steps"]?.jsonPrimitive?.contentOrNull ?: return
    Diag.log("engine", "$what steps — $steps")
}

internal fun reportSolvers(obj: JsonObject) {
    val attempts = (obj["solvers"] as? JsonArray)?.map { it.jsonObject }.orEmpty()
    if (attempts.isEmpty()) return
    val answered = attempts.firstOrNull { (it["solved"]?.jsonPrimitive?.intOrNull ?: 0) > 0 }
    val message = "dewidebug solvers: ${attempts.joinToString(" -> ") { it.describeAttempt() }}; " +
        (answered?.let { "answered by ${it.text("provider")}" } ?: "nobody answered")
    if (answered != null) Diag.log("engine", message) else Diag.warn("engine", message)
}

private fun JsonObject.text(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

private fun JsonObject.describeAttempt(): String {
    val solved = this["solved"]?.jsonPrimitive?.intOrNull ?: 0
    val requests = this["requests"]?.jsonPrimitive?.intOrNull ?: 0
    val millis = this["ms"]?.jsonPrimitive?.longOrNull ?: 0
    val error = text("error")?.let { " ($it)" }.orEmpty()
    return "${text("provider") ?: "unknown"} solved $solved of $requests request(s) in ${millis}ms$error"
}

internal fun reportNotes(what: String, notes: List<String>) {
    if (notes.isEmpty()) return
    Diag.warn("engine", "yt-dlp reported ${notes.size} note(s) while $what: ${notes.joinToString(" | ")}")
}
