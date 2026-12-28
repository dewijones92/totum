package com.dewijones92.totum.tv

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.TvMemory
import com.dewijones92.totum.playback.cast.tv.dlna.SenderMemory

internal enum class TvAsk { OPEN_THE_PAGE, THERE_IS_NO_PAGE }

internal class TvReady(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val memory: TvMemory,
    private val others: SenderMemory,
) {
    var wanted by mutableStateOf(prefs.getBoolean(WANTED, true))
        private set

    var ask by mutableStateOf<TvAsk?>(null)
        private set

    var opensThePage = false
        private set

    val needed: Boolean get() = wanted && (memory.phones().isNotEmpty() || others.wanted)

    private val somebodyMaySend: Boolean
        get() = memory.phones().isNotEmpty() || others.wanted && others.allowed().isNotEmpty()

    private val opensFreely: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || Settings.canDrawOverlays(context)

    fun settle(why: String) {
        look()
        val service = Intent(context, TvReadyService::class.java)
        runCatching {
            if (needed) ContextCompat.startForegroundService(context, service) else context.stopService(service)
        }.onFailure { Diag.warn(TAG, "dewidebug Android did not let this TV stay ready ($why)", it) }
        Diag.log(
            TAG,
            "dewidebug ready all the time: $needed " +
                "[$why, switch=$wanted, other apps=${others.wanted}, opens freely=$opensFreely]",
        )
    }

    fun look() {
        opensThePage = false
        ask = when {
            !needed || !somebodyMaySend || opensFreely || prefs.getBoolean(ASKED, false) -> null
            else -> ask ?: TvAsk.OPEN_THE_PAGE
        }
    }

    fun turn() {
        wanted = !wanted
        prefs.edit { putBoolean(WANTED, wanted) }
        settle("the switch")
    }

    fun openThePage() {
        val page = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
        opensThePage = true
        try {
            context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            opensThePage = false
            ask = TvAsk.THERE_IS_NO_PAGE
            Diag.log(TAG, "dewidebug this TV has no page for opening over other apps: ${e.message}")
        }
    }

    fun answered() {
        prefs.edit { putBoolean(ASKED, true) }
        look()
    }

    private companion object {
        const val TAG = "tv-receiver"
        const val WANTED = "ready-all-the-time"
        const val ASKED = "asked-to-open-over-others"
    }
}
