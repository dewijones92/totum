package com.dewijones92.totum.ytdlp.bridge

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val FAULT_DETAIL_CHARS = 300

public fun faultSummary(error: Throwable): String {
    val said = error.message?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
    return listOfNotNull(error.javaClass.simpleName, said).joinToString(": ")
}

public fun bridgeFaultJson(function: String, error: Throwable): String {
    val detail = "❌ The Python engine hit an error in $function and stopped: ${faultSummary(error)}"
        .take(FAULT_DETAIL_CHARS)
    return JsonObject(
        mapOf(
            "ok" to JsonPrimitive(false),
            "kind" to JsonPrimitive("extractor"),
            "detail" to JsonPrimitive(detail),
        ),
    ).toString()
}
