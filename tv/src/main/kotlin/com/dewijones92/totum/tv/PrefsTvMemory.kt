package com.dewijones92.totum.tv

import android.content.SharedPreferences
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.PairedPhone
import com.dewijones92.totum.playback.cast.tv.TvMemory
import com.dewijones92.totum.playback.cast.tv.TvVisit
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
            .map { PairedPhone(it.getString("id"), it.getString("name"), it.getString("secret"), visitOf(it)) }
    } catch (e: JSONException) {
        Diag.warn("tv-receiver", "dewidebug the paired phones could not be read, so each has to pair again", e)
        emptyList()
    }

    @Synchronized
    override fun keep(phone: PairedPhone) {
        write(phones().filter { it.id != phone.id } + phone)
        onChange()
    }

    @Synchronized
    override fun renew(phone: PairedPhone) = write(phones().map { if (it.id == phone.id) phone else it })

    @Synchronized
    override fun forget(phoneId: String) {
        write(phones().filter { it.id != phoneId })
        onChange()
    }

    /** A visit that lost its times is one that is over. */
    private fun visitOf(phone: JSONObject): TvVisit? = phone.optJSONObject(VISIT)
        ?.let { TvVisit(beganMs = it.optLong(BEGAN), usedMs = it.optLong(USED)) }

    private fun write(phones: List<PairedPhone>) {
        val all = JSONArray()
        phones.forEach { phone ->
            val visit = phone.visit?.let { JSONObject().put(BEGAN, it.beganMs).put(USED, it.usedMs) }
            all.put(
                JSONObject().put("id", phone.id).put("name", phone.name).put("secret", phone.secret).put(VISIT, visit),
            )
        }
        prefs.edit { putString(PHONES, all.toString()) }
    }

    private companion object {
        const val TV = "tv-id"
        const val PHONES = "phones"
        const val VISIT = "visit"
        const val BEGAN = "began"
        const val USED = "used"
    }
}
