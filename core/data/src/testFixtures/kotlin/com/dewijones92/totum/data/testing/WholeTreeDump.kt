package com.dewijones92.totum.data.testing

import com.dewijones92.totum.common.ReportRedactor
import com.dewijones92.totum.common.testing.EveryRuleRedactor
import com.dewijones92.totum.data.ask.state.AppState
import com.dewijones92.totum.data.ask.state.AppStateBuilder
import com.dewijones92.totum.data.ask.state.AppStateInputs
import com.dewijones92.totum.data.ask.state.StateJson
import com.dewijones92.totum.data.backup.BackupCodec
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.diagnostics.PreferenceFiles
import com.dewijones92.totum.data.diagnostics.StateDump
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToStream
import java.io.ByteArrayOutputStream

/** A dump as it was made before ADR 266: every tree whole in memory, every rule run over every string. */
public class WholeTreeDump(given: AppStateInputs, preferences: Map<String, Map<String, Any?>>, installId: String) {

    private val kept = preferences.filterKeys { file ->
        PreferenceFiles.CREDENTIALS.none { file == it || file.startsWith("${it}_") }
    }
    private val inputs = given.copy(
        secrets = given.secrets + (preferences - kept.keys).values.flatMap { it.values }.filterIsInstance<String>(),
    )
    private val redactor = EveryRuleRedactor(inputs.secrets, inputs.hosts, keepIdentifiers = true, names = inputs.names)

    private val names = HashMap<String, String>()

    public var droppedKeys: Int = 0
        private set
    public var redactedValues: Int = 0
        private set

    @OptIn(ExperimentalSerializationApi::class)
    public val text: String = ByteArrayOutputStream()
        .also { StateJson.encodeToStream(JsonElement.serializer(), clean(tree(installId)), it) }
        .toByteArray().toString(Charsets.UTF_8)

    private fun tree(installId: String): JsonObject = JsonObject(
        mapOf(
            "format" to JsonPrimitive(StateDump.FORMAT),
            "kind" to JsonPrimitive(StateDump.KIND),
            "takenAtMs" to JsonPrimitive(inputs.nowMs),
            "appVersion" to JsonPrimitive(inputs.appVersion),
            "installId" to JsonPrimitive(installId),
            "backup" to backup(),
            "state" to state(),
            "preferences" to JsonObject(kept.toSortedMap().mapValues { (_, values) -> file(values) }),
        ),
    )

    private fun backup(): JsonElement = StateJson.parseToJsonElement(
        BackupCodec.encode(inputs.backup.copy(queue = inputs.queue.entries.map { it.item.toBackup() })),
    )

    private fun state(): JsonElement =
        clean(
            StateJson.encodeToJsonElement(
                AppState.serializer(),
                PlainGathering(inputs).over(AppStateBuilder.gather(inputs).state),
            ),
        )

    private fun file(values: Map<String, Any?>): JsonObject = JsonObject(
        values.toSortedMap().mapValues { (key, value) ->
            when (value) {
                is String -> AppStateBuilder.settings(mapOf(key to value))[key] ?: JsonPrimitive(value)
                is Boolean -> JsonPrimitive(value)
                is Number -> JsonPrimitive(value)
                is Collection<*> -> JsonArray(value.map { JsonPrimitive(it.toString()) }.sortedBy { it.content })
                else -> JsonPrimitive(value?.toString())
            }
        },
    )

    private fun clean(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> {
            val safe = element.filterKeys { !ReportRedactor.isSecretKey(it) }
            droppedKeys += element.size - safe.size
            JsonObject(
                LinkedHashMap<String, JsonElement>().also { named ->
                    safe.forEach { (key, value) -> named[freeName(key, named)] = clean(value) }
                },
            )
        }
        is JsonArray -> JsonArray(element.map(::clean))
        is JsonPrimitive -> if (element.isString) cleanText(element.content) else element
    }

    private fun freeName(key: String, taken: Map<String, JsonElement>): String {
        val name = names.getOrPut(key) { redactor.redact(key) }
        if (name != key) redactedValues++
        var free = name
        var number = 2
        while (free in taken) free = "$name (${number++})"
        return free
    }

    private fun cleanText(text: String): JsonPrimitive {
        val cleaned = redactor.redact(text)
        if (cleaned != text) redactedValues++
        return JsonPrimitive(cleaned)
    }
}
