package com.dewijones92.totum.playback.cast

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.VideoCodecFamily

internal class PrefsRefusalStore(context: Context) : RefusalStore {

    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun load(): Map<String, Map<VideoCodecFamily, Long>> = prefs.all.mapNotNull { (model, value) ->
        val families = (value as? Set<*>).orEmpty().mapNotNull { familyAndTime("$it") }.toMap()
        families.takeIf { it.isNotEmpty() }?.let { model to it }
    }.toMap()

    /** What an older version kept has no time, so nobody knows whether it is still true, and it is left out. */
    private fun familyAndTime(line: String): Pair<VideoCodecFamily, Long>? {
        val family = VideoCodecFamily.entries.firstOrNull { it.name == line.substringBefore(AT) }
        val atMs = line.substringAfter(AT, "").toLongOrNull()
        return if (family == null || atMs == null) null else family to atMs
    }

    override fun save(refusals: Map<String, Map<VideoCodecFamily, Long>>) {
        prefs.edit {
            clear()
            refusals.forEach { (model, families) ->
                putStringSet(model, families.map { (family, atMs) -> "${family.name}$AT$atMs" }.toSet())
            }
        }
        Diag.log("cast", "dewidebug codec refusals saved: ${refusals.mapValues { (_, v) -> v.keys.map { it.name } }}")
    }

    private companion object {
        const val FILE = "totum_cast_codec_refusals"
        const val AT = "@"
    }
}

/** What each device refused before, and the sound chosen for it. */
internal class PrefsMemoryStore(context: Context) : MemoryStore {

    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun load(): String? = prefs.getString(KEY, null)

    override fun save(text: String) = prefs.edit { putString(KEY, text) }

    private companion object {
        const val FILE = "totum_cast_sending_memory"
        const val KEY = "kept"
    }
}
