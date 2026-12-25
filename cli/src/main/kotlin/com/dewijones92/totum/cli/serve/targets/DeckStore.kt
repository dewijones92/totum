package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.download.salvageRows
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsJson
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File

internal class DeckStore(private val file: File) {

    fun save(state: TargetState, id: String, brokenOff: List<BrokenOffPlace> = emptyList()) {
        runCatching { file.writeTextReplacing(textOf(state, brokenOff)) }
            .onFailure { Diag.warn("targets", "dewidebug $id: queue not saved: $it") }
    }

    fun restore(id: String): TargetState? {
        if (!file.exists()) return null
        return runCatching { TargetsJson.decodeFromString(TargetState.serializer(), file.readText()) }
            .onFailure {
                Diag.warn("targets", "dewidebug $id: saved queue unreadable, starting empty: $it")
                file.keepAsideUnreadable("targets", "$id: the saved queue could not be read")
            }
            .getOrNull()
    }

    fun brokenOff(id: String): List<BrokenOffPlace> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val field = TargetsJson.parseToJsonElement(file.readText()).jsonObject[BROKEN_OFF] ?: return emptyList()
            salvageRows(TargetsJson, BrokenOffPlace.serializer(), field.toString()).also { read ->
                read.dropped.forEach {
                    Diag.warn("targets", "dewidebug $id: a place where a sound broke off is unreadable: ${it.reason}")
                }
            }.rows
        }
            .onFailure { Diag.warn("targets", "dewidebug $id: the places where sounds broke off are unreadable: $it") }
            .getOrDefault(emptyList())
    }

    private fun textOf(state: TargetState, brokenOff: List<BrokenOffPlace>): String {
        if (brokenOff.isEmpty()) return TargetsJson.encodeToString(TargetState.serializer(), state)
        val queue = TargetsJson.encodeToJsonElement(TargetState.serializer(), state).jsonObject
        val places = TargetsJson.encodeToJsonElement(ListSerializer(BrokenOffPlace.serializer()), brokenOff)
        return JsonObject(queue + (BROKEN_OFF to places)).toString()
    }

    private companion object {
        const val BROKEN_OFF = "brokenOff"
    }
}
