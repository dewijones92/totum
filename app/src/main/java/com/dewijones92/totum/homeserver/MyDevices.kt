package com.dewijones92.totum.homeserver

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.DeviceBookApi
import com.dewijones92.totum.data.home.DeviceLabels
import com.dewijones92.totum.data.home.DeviceTeller
import com.dewijones92.totum.data.home.SignedInDevicesApi
import com.dewijones92.totum.diagnostics.thisDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Everything behind the page 📱 My devices (ADR 341). */
class MyDevices(
    /** Who is signed in: the only list of devices there is. */
    val signedIn: SignedInDevicesApi,
    /** What is known about them. */
    val book: DeviceBookApi,
    val teller: DeviceTeller,
    val seen: SeenSignIns,
    val labels: DeviceLabelStore,
    val words: PrivateDeviceWords = PrivateDeviceWords { labels.labels.value.words },
    /** For a TV that is to be signed out while the server does not answer. Says to the person what comes of it. */
    val signOutTvLater: (id: String) -> String? = { null },
)

/** The sign-ins that were on the page before, or null when it was never opened: nothing is new to a first look. */
interface SeenSignIns {
    var ids: Set<String>?
}

class InMemorySeenSignIns(override var ids: Set<String>? = null) : SeenSignIns

/**
 * This device's own file about the devices. No report and no state dump holds it, and Android's
 * own backup leaves it out. Totum's backup takes the labels from it ([withDeviceLabels]).
 */
internal fun myDevicesFile(context: Context): SharedPreferences =
    context.getSharedPreferences("totum_my_devices", Context.MODE_PRIVATE)

class PrefsSeenSignIns(context: Context) : SeenSignIns {
    private val prefs = myDevicesFile(context)
    override var ids: Set<String>?
        get() = prefs.getStringSet(KEY, null)?.toSet()
        set(value) = prefs.edit { putStringSet(KEY, value) }

    private companion object {
        const val KEY = "seen_sign_ins"
    }
}

/** The labels, emojis and notes that were given to the devices on this one. [save] keeps them as text. */
class DeviceLabelStore(saved: String? = null, private val save: (String) -> Unit = {}) {
    private val now = MutableStateFlow(saved?.let(DeviceLabelsBackup::decoded) ?: DeviceLabels())
    val labels: StateFlow<DeviceLabels> = now.asStateFlow()

    @Synchronized
    fun change(how: (DeviceLabels) -> DeviceLabels) {
        val next = how(now.value)
        if (next == now.value) return
        save(DeviceLabelsBackup.encoded(next))
        now.value = next
        Diag.log("devices", "dewidebug ${next.devices.size} device(s) have a label or a note here")
    }
}

internal fun deviceLabelsKeptOn(context: Context): DeviceLabelStore {
    val prefs = myDevicesFile(context)
    return DeviceLabelStore(prefs.getString(LABELS, null)) { prefs.edit { putString(LABELS, it) } }
}

private const val LABELS = "labels"

/**
 * The names this app has read of the devices since it started, and the labels and notes it keeps. Nothing logs them.
 * Should one get into a text all the same, the redactor knows it from here.
 *
 * The redactor takes out a name of six letters or more wherever it stands. So a name that tells nothing about anybody
 * is not given to it: a label "Tablet" would take that word out of a whole report. [model] is what this device is:
 * every report says it, and it was the device's name in a sign-in from before ADR 341.
 */
class PrivateDeviceWords(
    private val model: Set<String> = emptySet(),
    private val kept: () -> Set<String> = { emptySet() },
) {
    @Volatile
    private var read: Set<String> = emptySet()

    val all: Set<String> get() = (read + kept()).filterNotTo(mutableSetOf(), ::tellsNothing)

    @Synchronized
    fun add(words: Collection<String>) {
        read = read + words.map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun tellsNothing(name: String): Boolean =
        model.any { it.equals(name.trim(), ignoreCase = true) } ||
            WORD.findAll(name).all { it.value.lowercase() in EVERYDAY }

    private companion object {
        val WORD = Regex("""[\p{L}\p{N}]+""")

        /** Words that reports use themselves. None of them is a first name too. */
        val EVERYDAY = listOf(
            "a an big main my new old our small spare the",
            "android browser cast castbay chromecast computer device devices dlna google home laptop phone player",
            "remote screen server speaker speakers tab tablet tablets television totum tv youtube",
            "audio battery broken charging download downloads mobile music network offline online paused playback",
            "playing podcast podcasts queue radio silent sound stopped stream streaming video videos volume wifi",
        ).flatMap { it.split(' ') }.toSet()
    }
}

/** What the maker calls this device, in the ways that reports and older sign-ins write it. */
internal fun modelOfThisDevice(): Set<String> = setOf(Build.MODEL, thisDevice())
