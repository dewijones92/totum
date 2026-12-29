package com.dewijones92.totum.homeserver

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.targets.RequesterIdentity

/** Where the name somebody typed for this device is kept. It never goes into a backup: it is this device's alone. */
interface ChosenName {
    var value: String
}

class InMemoryChosenName(override var value: String = "") : ChosenName

class PrefsChosenName(context: Context) : ChosenName {
    private val prefs = myDevicesFile(context)
    override var value: String
        get() = prefs.getString(KEY, null).orEmpty()
        set(value) = prefs.edit { putString(KEY, value) }

    private companion object {
        const val KEY = "sign_in_name"
    }
}

/**
 * What this device is called where the home server lists its sign-ins.
 *
 * The server keeps one sign-in per name, so two tablets of one model that sent only their model signed each other out
 * in turn. A few letters of this device's own [id] follow the name, as they do in the Pi's queues, so no two devices
 * share one and a device that signs in again still replaces only itself (ADR 341).
 */
class SignInName(
    private val id: () -> String,
    private val givenInAndroid: () -> String,
    private val chosen: ChosenName,
) {
    fun plain(): String = chosen.value.ifBlank(givenInAndroid).trim()

    fun forSigningIn(): String = RequesterIdentity.labelFor(plain().take(LONGEST).trim(), id())

    fun choose(name: String) {
        val typed = name.trim().take(LONGEST).trim()
        chosen.value = if (typed == givenInAndroid().trim()) "" else typed
        val whose = if (chosen.value.isBlank()) "Android's" else "a typed one"
        Diag.log("auth", "dewidebug the name of this device at the home server is now $whose")
    }

    companion object {
        /** The server cuts a name at 60, and the letters of the id must be inside that. */
        const val LONGEST = 50
    }
}

/** The name its person gave this device in Android's settings, or its model where there is none. */
internal fun nameGivenInAndroid(context: Context): String =
    Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
        ?: Build.MODEL
