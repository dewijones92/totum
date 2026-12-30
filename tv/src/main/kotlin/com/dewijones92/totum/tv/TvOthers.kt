package com.dewijones92.totum.tv

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.dlna.Sender
import com.dewijones92.totum.playback.cast.tv.dlna.SenderMemory
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal class TvOthers(private val prefs: SharedPreferences, private val onChange: (String) -> Unit) : SenderMemory {
    override var wanted: Boolean by mutableStateOf(prefs.getBoolean(WANTED, true))
        private set

    private var known: List<Sender> by mutableStateOf(read())

    override fun allowed(): List<Sender> = known

    @Synchronized
    override fun allow(sender: Sender) = write(known.filter { it.address != sender.address } + sender)

    @Synchronized
    override fun forget(address: String) = write(known.filter { it.address != address })

    fun turn() {
        wanted = !wanted
        prefs.edit { putBoolean(WANTED, wanted) }
        Diag.log(TAG, "dewidebug other apps may send to this TV: $wanted, switched by hand")
        onChange("the switch for other apps")
    }

    private fun write(senders: List<Sender>) {
        val all = JSONArray()
        senders.forEach { all.put(JSONObject().put("address", it.address).put("name", it.name)) }
        prefs.edit { putString(ALLOWED, all.toString()) }
        known = senders
        onChange("the allowed devices changed")
    }

    private fun read(): List<Sender> = try {
        val all = JSONArray(prefs.getString(ALLOWED, null) ?: "[]")
        (0 until all.length()).map(all::getJSONObject).map { Sender(it.getString("address"), it.getString("name")) }
    } catch (e: JSONException) {
        Diag.warn(TAG, "dewidebug the allowed devices could not be read, so each is asked about again", e)
        emptyList()
    }

    private companion object {
        const val TAG = "tv-dlna"
        const val WANTED = "other-apps-may-send"
        const val ALLOWED = "allowed-senders"
    }
}
