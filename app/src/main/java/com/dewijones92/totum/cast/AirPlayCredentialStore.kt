package com.dewijones92.totum.cast

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import java.util.concurrent.ConcurrentHashMap

interface AirPlayCredentialStore {
    fun load(key: String): HapCredentials?
    fun save(key: String, credentials: HapCredentials)
    fun forget(key: String)
}

class SharedPrefsAirPlayCredentialStore(
    private val prefs: SharedPreferences,
) : AirPlayCredentialStore {

    constructor(
        context: Context,
        prefsName: String = PREFS_NAME,
    ) : this(context.getSharedPreferences(prefsName, Context.MODE_PRIVATE))

    override fun load(key: String): HapCredentials? {
        val raw = prefs.getString(key, null) ?: return null
        val parsed = HapCredentials.parse(raw)
        if (parsed == null) {
            Diag.warn(TAG, "dewidebug AirPlay credentials for key=$key could not be parsed; ignoring")
        }
        return parsed
    }

    override fun save(key: String, credentials: HapCredentials) {
        prefs.edit { putString(key, credentials.toWireString()) }
        Diag.log(TAG, "dewidebug saved AirPlay credentials for key=$key")
    }

    override fun forget(key: String) {
        prefs.edit { remove(key) }
        Diag.log(TAG, "dewidebug forgot AirPlay credentials for key=$key")
    }

    companion object {
        const val PREFS_NAME: String = "totum_airplay_credentials"
        private const val TAG = "airplay-creds"
    }
}

class InMemoryAirPlayCredentialStore : AirPlayCredentialStore {
    private val stored = ConcurrentHashMap<String, HapCredentials>()

    override fun load(key: String): HapCredentials? = stored[key]

    override fun save(key: String, credentials: HapCredentials) {
        stored[key] = credentials
    }

    override fun forget(key: String) {
        stored.remove(key)
    }
}
