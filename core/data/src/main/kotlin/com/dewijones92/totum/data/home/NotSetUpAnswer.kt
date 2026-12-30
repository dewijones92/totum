package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.ask.AskJson
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The home server's word that a part of it was never set up, so asking again soon is no use. It has a field of its own,
 * because an older one gave the same status and words when Jellyfin was only down. Without the field it is a fault.
 */
public object NotSetUpAnswer {
    public const val CODE: Int = 503
    private const val FIELD = "notSetUp"

    public fun of(reason: String): String = buildJsonObject {
        put("error", reason)
        put(FIELD, true)
    }.toString()

    public fun isSaidIn(body: String): Boolean = runCatching {
        AskJson.parseToJsonElement(body).jsonObject[FIELD]?.jsonPrimitive?.booleanOrNull == true
    }.getOrDefault(false)
}
