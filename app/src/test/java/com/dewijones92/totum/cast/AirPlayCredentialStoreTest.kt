package com.dewijones92.totum.cast

import android.content.SharedPreferences
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class AirPlayCredentialStoreTest {

    private class FakeSharedPreferences : SharedPreferences {
        val values = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = key in values
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removed = mutableSetOf<String>()
            private var cleared = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) removed += key }
            override fun clear() = apply { cleared = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (cleared) values.clear()
                removed.forEach(values::remove)
                values.putAll(pending)
            }
        }
    }

    private val creds = HapCredentials(
        ltpk = ByteArray(32) { 0xAB.toByte() },
        ltsk = ByteArray(32) { 0xCD.toByte() },
        atvId = "LG-TV".toByteArray(),
        clientId = "TOTUM-PHONE".toByteArray(),
    )

    @Test
    fun `SharedPrefsAirPlayCredentialStore round-trips credentials, forgets cleanly, and never logs secrets`() {
        val prefs = FakeSharedPreferences()
        val store = SharedPrefsAirPlayCredentialStore(prefs)
        val logged = mutableListOf<String>()
        val previous = Diag.sink
        Diag.sink = { _, _, message, _ -> logged += message }
        try {
            assertNull(store.load("AA:BB"))

            store.save("AA:BB", creds)
            assertEquals(creds, store.load("AA:BB"))

            store.forget("AA:BB")
            assertNull(store.load("AA:BB"))
        } finally {
            Diag.sink = previous
        }

        val secretPrefix = creds.toWireString().take(16)
        assertFalse(
            "credentials must never appear in logs",
            logged.any { it.contains(secretPrefix, ignoreCase = true) },
        )
    }

    @Test
    fun `SharedPrefsAirPlayCredentialStore returns null on malformed stored value`() {
        val prefs = FakeSharedPreferences()
        prefs.values["broken"] = "not-a-valid-hap-string"
        val store = SharedPrefsAirPlayCredentialStore(prefs)

        assertNull(store.load("broken"))
    }
}
