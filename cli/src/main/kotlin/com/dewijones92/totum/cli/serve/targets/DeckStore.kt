package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.download.salvageRows
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsJson
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File

internal class DeckExtras(
    val brokenOff: List<BrokenOffPlace> = emptyList(),
    val phones: Map<String, String> = emptyMap(),
    val startPlaces: List<StartPlace> = emptyList(),
)

internal class DeckStore(private val file: File) {

    fun save(state: TargetState, id: String, extras: DeckExtras = DeckExtras()) {
        runCatching { file.writeTextReplacing(textOf(state, extras), ownerOnly = true) }
            .onFailure { Diag.warn("targets", "dewidebug $id: queue not saved: $it") }
    }

    fun erase(id: String, why: String) {
        val unreadable = "${file.name}.unreadable-"
        file.absoluteFile.parentFile?.listFiles { _, name -> name.startsWith(unreadable) }?.forEach { it.delete() }
        if (!file.exists()) return
        if (file.delete()) {
            Diag.log("targets", "dewidebug $id: its saved queue was deleted ($why)")
        } else {
            Diag.warn("targets", "dewidebug $id: its saved queue could not be deleted ($why)")
        }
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

    fun extras(id: String): DeckExtras {
        if (!file.exists()) return DeckExtras()
        val saved = runCatching { TargetsJson.parseToJsonElement(file.readText()).jsonObject }.getOrNull()
            ?: return DeckExtras()
        return DeckExtras(
            read(id, "places where sounds broke off") { saved[BROKEN_OFF]?.let { brokenOffIn(it, id) } }.orEmpty(),
            read(id, "phones that queued the items") {
                saved[PHONES]?.let { TargetsJson.decodeFromJsonElement(phonesSerializer, it) }
            }.orEmpty(),
            read(id, "places to start items at") {
                saved[START_PLACES]?.let { TargetsJson.decodeFromJsonElement(startPlacesSerializer, it) }
            }.orEmpty(),
        )
    }

    private fun <T> read(id: String, what: String, from: () -> T?): T? = runCatching(from)
        .onFailure { Diag.warn("targets", "dewidebug $id: the $what are unreadable: ${it.javaClass.simpleName}") }
        .getOrNull()

    private fun brokenOffIn(field: JsonElement, id: String): List<BrokenOffPlace> {
        val read = salvageRows(TargetsJson, BrokenOffPlace.serializer(), field.toString())
        read.dropped.forEach {
            Diag.warn("targets", "dewidebug $id: a place where a sound broke off is unreadable: ${it.reason}")
        }
        return read.rows
    }

    private fun textOf(state: TargetState, extras: DeckExtras): String {
        val beside = buildMap {
            if (extras.brokenOff.isNotEmpty()) {
                put(BROKEN_OFF, TargetsJson.encodeToJsonElement(brokenOffSerializer, extras.brokenOff))
            }
            if (extras.phones.isNotEmpty()) {
                put(PHONES, TargetsJson.encodeToJsonElement(phonesSerializer, extras.phones))
            }
            if (extras.startPlaces.isNotEmpty()) {
                put(START_PLACES, TargetsJson.encodeToJsonElement(startPlacesSerializer, extras.startPlaces))
            }
        }
        if (beside.isEmpty()) return TargetsJson.encodeToString(TargetState.serializer(), state)
        val queue = TargetsJson.encodeToJsonElement(TargetState.serializer(), state).jsonObject
        return JsonObject(queue + beside).toString()
    }

    private companion object {
        const val BROKEN_OFF = "brokenOff"
        const val PHONES = "phones"
        const val START_PLACES = "startPlaces"
        val brokenOffSerializer = ListSerializer(BrokenOffPlace.serializer())
        val phonesSerializer = MapSerializer(String.serializer(), String.serializer())
        val startPlacesSerializer = ListSerializer(StartPlace.serializer())
    }
}
