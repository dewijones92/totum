package com.dewijones92.totum.browser.app

import android.annotation.SuppressLint
import android.content.Context
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

internal object Engine {
    private var started: GeckoRuntime? = null

    fun runtime(context: Context): GeckoRuntime = started ?: GeckoRuntime.create(
        context.applicationContext,
        GeckoRuntimeSettings.Builder()
            .aboutConfigEnabled(false)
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

    @SuppressLint("UnsafeOptInUsageError")
    fun shutTheWayHome(): GeckoResult<Void> = GeckoPreferenceController.setGeckoPref(
        "network.lna.allow_top_level_navigation",
        false,
        GeckoPreferenceController.PREF_BRANCH_USER,
    )
}

internal inline fun <T> GeckoResult<T>.whenDone(
    crossinline good: (T?) -> Unit,
    crossinline bad: (Throwable?) -> Unit,
) = accept({ good(it) }, { bad(it) })
