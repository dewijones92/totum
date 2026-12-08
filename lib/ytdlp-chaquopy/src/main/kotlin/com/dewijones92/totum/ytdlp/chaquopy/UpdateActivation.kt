package com.dewijones92.totum.ytdlp.chaquopy

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What `totum_bootstrap.activate` answered: whether the cached update is in use, and the versions involved. */
internal data class UpdateActivation(
    val active: Boolean,
    val detail: String,
    val ytDlp: String?,
    val solver: String?,
    val required: String?,
) {
    /** One log line saying what happened to [update] and why, with every version that mattered. */
    fun describe(update: CachedUpdate?): String = when {
        update == null -> "no downloaded update is cached; the bundled yt-dlp is in use"
        active ->
            "ACTIVE: downloaded yt-dlp $ytDlp (cached ${update.version}) with yt-dlp-ejs $solver " +
                "(${if (update.solver == null) "the bundled one" else "cached ${update.solver.name}"}), " +
                "which yt-dlp needs at $required"
        else ->
            "REJECTED: downloaded yt-dlp ${update.version} cannot run here ($detail); yt-dlp-ejs seen=$solver " +
                "needed=$required, solver wheel=${update.solver?.name ?: "none cached"}; the update is dropped and " +
                "the bundled yt-dlp stays in use"
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): UpdateActivation? = runCatching {
            val obj = json.parseToJsonElement(text).jsonObject
            UpdateActivation(
                active = obj["active"]?.jsonPrimitive?.booleanOrNull ?: return null,
                detail = obj["detail"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                ytDlp = obj["yt_dlp"]?.jsonPrimitive?.contentOrNull,
                solver = obj["solver"]?.jsonPrimitive?.contentOrNull,
                required = obj["required"]?.jsonPrimitive?.contentOrNull,
            )
        }.getOrNull()
    }
}
