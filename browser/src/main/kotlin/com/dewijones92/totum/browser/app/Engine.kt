package com.dewijones92.totum.browser.app

import android.annotation.SuppressLint
import android.content.Context
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import java.io.File

internal object Engine {
    private const val COOKIES_ARE_OVERWRITTEN_AT_ONCE = """prefs:
  network.cookie.db.maxWalBytes: 32768
  network.cookie.db.journalOverheadBytes: 0
"""
    const val COUNTS_AS_THE_INTERNET = "network.lna.address_space.public.override"
    private var started: GeckoRuntime? = null

    fun runtime(context: Context): GeckoRuntime = started ?: GeckoRuntime.create(
        context.applicationContext,
        GeckoRuntimeSettings.Builder()
            .aboutConfigEnabled(false)
            .configFilePath(rules(context).path)
            .consoleOutput(false)
            .debugLogging(false)
            .extensionsWebAPIEnabled(false)
            .globalPrivacyControlEnabled(true)
            .loginAutofillEnabled(false)
            .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM)
            .remoteDebuggingEnabled(false)
            .setLnaBlocking(true)
            .setLnaEnabled(true)
            .build(),
    ).also { started = it }

    private fun rules(context: Context): File =
        File(context.noBackupFilesDir, "engine.yaml").apply { writeText(COOKIES_ARE_OVERWRITTEN_AT_ONCE) }

    @SuppressLint("UnsafeOptInUsageError")
    fun shutTheWayHome(doorstep: String?): GeckoResult<Void> {
        val place = doorstep ?: return GeckoResult.fromException(IllegalStateException("no doorstep"))
        val rules = GeckoPreferenceController.PREF_BRANCH_USER
        return GeckoPreferenceController.setGeckoPref("network.lna.allow_top_level_navigation", false, rules)
            .then { GeckoPreferenceController.setGeckoPref(COUNTS_AS_THE_INTERNET, place, rules) }
    }
}

internal inline fun <T> GeckoResult<T>.whenDone(
    crossinline good: (T?) -> Unit,
    crossinline bad: (Throwable?) -> Unit,
) = accept({ good(it) }, { bad(it) })
