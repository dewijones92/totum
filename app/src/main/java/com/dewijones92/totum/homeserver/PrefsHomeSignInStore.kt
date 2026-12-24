package com.dewijones92.totum.homeserver

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.data.home.HomeSignInStore
import com.dewijones92.totum.data.home.PendingSignIn

/** Written before the browser opens, because Android may end the app while the browser is in front. */
class PrefsHomeSignInStore(context: Context, prefsName: String = PREFS) : HomeSignInStore {

    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override var pending: PendingSignIn?
        get() {
            val state = prefs.getString(STATE, null) ?: return null
            return PendingSignIn(
                base = prefs.getString(BASE, null) ?: return null,
                state = state,
                verifier = prefs.getString(VERIFIER, null) ?: return null,
                startedAtMs = prefs.getLong(STARTED, 0L),
            )
        }
        set(value) = prefs.edit(commit = true) {
            if (value == null) {
                listOf(BASE, STATE, VERIFIER, STARTED).forEach(::remove)
            } else {
                putString(BASE, value.base)
                putString(STATE, value.state)
                putString(VERIFIER, value.verifier)
                putLong(STARTED, value.startedAtMs)
            }
        }

    override var givesCodes: String?
        get() = prefs.getString(GIVES_CODES, null)
        set(value) = prefs.edit { putString(GIVES_CODES, value) }

    companion object {
        const val PREFS = "totum_home_sign_in"
        private const val BASE = "base"
        private const val STATE = "state"
        private const val VERIFIER = "verifier"
        private const val STARTED = "started_at_ms"
        private const val GIVES_CODES = "gives_codes"
    }
}
