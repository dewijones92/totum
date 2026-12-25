package com.dewijones92.totum.backup.drive

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag

data class BackupLocation(val uri: String, val isFolder: Boolean) {
    val place: BackupPlace get() = BackupPlace.of(this)

    override fun toString(): String = "${if (isFolder) "folder" else "single file"} on ${place.logged}"
}

interface BackupLocationStore {
    val current: BackupLocation?
    var neverAsk: Boolean

    fun set(location: BackupLocation?)

    fun isOurs(location: BackupLocation): Boolean

    fun makeOurs(location: BackupLocation)

    fun makeNotOurs(location: BackupLocation)
}

class InMemoryBackupLocationStore(override var current: BackupLocation? = null) : BackupLocationStore {
    override var neverAsk: Boolean = false
    private val ours = listOfNotNull(current?.uri).toMutableSet()

    override fun set(location: BackupLocation?) {
        current = location
    }

    override fun isOurs(location: BackupLocation): Boolean = location.uri in ours

    override fun makeOurs(location: BackupLocation) {
        ours += location.uri
    }

    override fun makeNotOurs(location: BackupLocation) {
        ours -= location.uri
    }
}

class SharedPrefsBackupLocationStore(context: Context) : BackupLocationStore {
    private val prefs = context.getSharedPreferences("totum_drive_backup", Context.MODE_PRIVATE)

    override val current: BackupLocation?
        get() = prefs.getString(KEY_URI, null)?.let { BackupLocation(it, prefs.getBoolean(KEY_FOLDER, true)) }

    override var neverAsk: Boolean
        get() = prefs.getBoolean(KEY_NEVER_ASK, false)
        set(value) {
            prefs.edit { putBoolean(KEY_NEVER_ASK, value) }
            Diag.log("backup", "never ask about Drive backup: $value")
        }

    private val ours: Set<String>
        get() = prefs.getStringSet(KEY_OURS, null) ?: setOfNotNull(current?.uri)

    override fun isOurs(location: BackupLocation): Boolean = location.uri in ours

    override fun makeOurs(location: BackupLocation) {
        if (isOurs(location)) return
        val now = ours + location.uri
        prefs.edit { putStringSet(KEY_OURS, now) }
    }

    override fun makeNotOurs(location: BackupLocation) {
        val now = ours - location.uri
        prefs.edit { putStringSet(KEY_OURS, now) }
    }

    override fun set(location: BackupLocation?) {
        val before = ours
        prefs.edit {
            putStringSet(KEY_OURS, before)
            if (location == null) {
                remove(
                    KEY_URI
                )
            } else {
                putString(KEY_URI, location.uri).putBoolean(KEY_FOLDER, location.isFolder)
            }
        }
    }

    private companion object {
        const val KEY_URI = "uri"
        const val KEY_FOLDER = "isFolder"
        const val KEY_OURS = "ours"
        const val KEY_NEVER_ASK = "neverAsk"
    }
}
