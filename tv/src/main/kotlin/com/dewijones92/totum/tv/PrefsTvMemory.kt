package com.dewijones92.totum.tv

import android.content.SharedPreferences
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.PairedPhone
import com.dewijones92.totum.playback.cast.tv.TvMemory
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

internal class PrefsTvMemory(private val prefs: SharedPreferences, private val onChange: () -> Unit) : TvMemory {

    val tvId: String by lazy {
        prefs.getString(TV, null) ?: "tv-${UUID.randomUUID()}".also { prefs.edit { putString(TV, it) } }
    }

    @Synchronized
    override fun phones(): List<PairedPhone> = try {
        val all = JSONArray(prefs.getString(PHONES, null) ?: "[]")
        (0 until all.length()).map(all::getJSONObject)
            .map { PairedPhone(it.getString("id"), it.getString("name"), it.getString("secret")) }
    } catch (e: JSONException) {
        Diag.warn("tv-receiver", "dewidebug the paired phones could not be read, so each has to pair again", e)
        emptyList()
    }

    @Synchronized
    override fun keep(phone: PairedPhone) = write(phones().filter { it.id != phone.id } + phone)

    override fun forgetAll() = write(emptyList())

    private fun write(phones: List<PairedPhone>) {
        val all = JSONArray()
        phones.forEach { all.put(JSONObject().put("id", it.id).put("name", it.name).put("secret", it.secret)) }
        prefs.edit { putString(PHONES, all.toString()) }
        onChange()
    }

    private companion object {
        const val TV = "tv-id"
        const val PHONES = "phones"
    }
}
