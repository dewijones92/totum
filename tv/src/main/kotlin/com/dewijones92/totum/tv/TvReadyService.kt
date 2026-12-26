package com.dewijones92.totum.tv

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.dewijones92.totum.common.Diag

class TvReadyService : Service() {
    private val home: TvHome get() = (application as TvApp).home

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val inFront = runCatching {
            ServiceCompat.startForeground(
                this,
                TvNotes.READY,
                home.notes.ready(),
                kindOfService(),
            )
        }.onFailure { Diag.warn(TAG, "dewidebug Android did not let this TV stay ready", it) }.isSuccess
        if (!inFront || !home.ready.needed) {
            stopSelf()
            return START_NOT_STICKY
        }
        home.open(TvHome.For.THE_SERVICE)
        return START_STICKY
    }

    private fun kindOfService(): Int = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        else -> 0
    }

    override fun onDestroy() {
        super.onDestroy()
        home.close(TvHome.For.THE_SERVICE)
    }

    private companion object {
        const val TAG = "tv-receiver"
    }
}

class TvStartsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        (context.applicationContext as TvApp).home.ready.settle("${intent.action}")
    }
}
