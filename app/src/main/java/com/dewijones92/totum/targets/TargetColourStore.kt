package com.dewijones92.totum.targets

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

interface TargetColourStore {
    fun load(): Map<String, Long>
    fun save(colours: Map<String, Long>)
}

class InMemoryTargetColours(private var held: Map<String, Long> = emptyMap()) : TargetColourStore {
    override fun load(): Map<String, Long> = held

    override fun save(colours: Map<String, Long>) {
        held = colours
    }
}

class PrefsTargetColours(context: Context) : TargetColourStore {
    private val prefs = context.getSharedPreferences("totum_target_colours", Context.MODE_PRIVATE)
    private val serializer = MapSerializer(String.serializer(), Long.serializer())

    override fun load(): Map<String, Long> {
        val earlier = prefs.contains(ASSIGNED_KEY)
        val chosen = runCatching {
            prefs.getString(KEY, null)?.let { Json.decodeFromString(serializer, it) }.orEmpty()
        }.onFailure { Diag.warn("targets", "dewidebug saved colour choices unreadable, using the names' colours", it) }
            .getOrDefault(emptyMap())
        if (earlier) {
            Diag.log(
                "targets",
                "dewidebug this phone holds colours from before a device's name set its colour (key $ASSIGNED_KEY); " +
                    "they are not read, because they cannot be told from choices. Colour choices read: ${chosen.size}",
            )
        }
        return chosen
    }

    override fun save(colours: Map<String, Long>) {
        prefs.edit { putString(KEY, Json.encodeToString(serializer, colours)) }
    }

    private companion object {
        const val KEY = "choices.v1"
        const val ASSIGNED_KEY = "colours"
    }
}
