package com.dewijones92.totum.video

import android.content.Context
import com.dewijones92.totum.data.jellyfin.JellyfinProgress
import com.dewijones92.totum.data.jellyfin.JellyfinProgressList
import com.dewijones92.totum.reminders.kit.JsonPrefs
import kotlinx.serialization.json.Json

internal class UnsentPositions(
    private val load: () -> List<JellyfinProgress> = { emptyList() },
    private val keep: (List<JellyfinProgress>) -> Unit = {},
) {
    private val held: MutableMap<String, JellyfinProgress> by lazy {
        load().associateByTo(LinkedHashMap()) { it.id }
    }

    @Synchronized
    fun put(progress: JellyfinProgress) {
        held[progress.id] = progress
        keep(held.values.toList())
    }

    @Synchronized
    fun of(jellyfinId: String): JellyfinProgress? = held[jellyfinId]

    @Synchronized
    fun oldestFirst(): List<JellyfinProgress> = held.values.sortedBy { it.atMs }

    @Synchronized
    fun remove(progress: JellyfinProgress): Boolean {
        if (held[progress.id] != progress) return false
        held.remove(progress.id)
        keep(held.values.toList())
        return true
    }

    companion object {
        private const val KEY = "unsent"
        private val json = Json { ignoreUnknownKeys = true }

        fun saved(context: Context): UnsentPositions {
            val prefs = JsonPrefs(context.applicationContext, "totum_jellyfin_unsent", JellyfinResumeStore.TAG)
            return UnsentPositions(
                load = { prefs.read(KEY, emptyList(), ::decode) },
                keep = { prefs.write(KEY, encode(it)) },
            )
        }

        fun encode(positions: List<JellyfinProgress>): String =
            json.encodeToString(JellyfinProgressList.serializer(), JellyfinProgressList(positions))

        fun decode(text: String): List<JellyfinProgress> =
            json.decodeFromString(JellyfinProgressList.serializer(), text).progress
    }
}
