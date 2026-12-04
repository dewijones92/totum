package com.dewijones92.totum.phonemedia

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.downloads.HoldBook
import com.dewijones92.totum.notifications.DownloadNotifications

internal class GooglePhotosKeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            Diag.log(TAG, "the Cancel button on the sign-in notification was tapped")
            cancelRequest?.invoke()
            return START_NOT_STICKY
        }
        val started = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notificationFor(this, phase),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        }
        started.onFailure {
            Diag.warn(TAG, "dewidebug the system refused to hold the process open for a Google Photos pick", it)
            stopSelf()
        }
        if (started.isSuccess) Diag.log(TAG, "dewidebug holding the process open for a Google Photos pick")
        if (book.arrived()) {
            Diag.log(TAG, "the hold was released before the service started; letting go now it has")
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Diag.log(TAG, "dewidebug the Google Photos hold ended: the service was destroyed")
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 7_820_001
        const val TAG = "google-photos"
        private const val ACTION_CANCEL = "com.dewijones92.totum.GOOGLE_PHOTOS_CANCEL"

        @Volatile
        private var cancelRequest: (() -> Unit)? = null

        @Volatile
        private var phase: PickPhase = PickPhase.SIGNING_IN

        private val book = HoldBook(TAG)

        internal fun notificationFor(context: Context, phase: PickPhase): Notification {
            DownloadNotifications.ensureChannel(context)
            val cancel = PendingIntent.getService(
                context,
                0,
                Intent(context, GooglePhotosKeepAliveService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(context, DownloadNotifications.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(context.getString(textFor(phase)))
                .setContentIntent(open)
                .addAction(0, context.getString(R.string.google_cancel), cancel)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setOngoing(true)
                .setSilent(true)
                .build()
        }

        private fun textFor(phase: PickPhase): Int = when (phase) {
            PickPhase.SIGNING_IN -> R.string.google_hold_signing_in
            PickPhase.CHOOSING -> R.string.google_hold_choosing
            PickPhase.WORKING -> R.string.google_hold_working
        }

        fun begin(context: Context, onCancel: () -> Unit) {
            cancelRequest = onCancel
            phase = PickPhase.SIGNING_IN
            val intent = Intent(context, GooglePhotosKeepAliveService::class.java)
            runCatching {
                book.hold(
                    true,
                    start = { ContextCompat.startForegroundService(context, intent) },
                    stop = { context.stopService(intent) },
                )
            }.onFailure { Diag.warn(TAG, "dewidebug could not start the Google Photos hold", it) }
        }

        fun update(context: Context, next: PickPhase) {
            phase = next
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                Diag.log(TAG, "the sign-in notification was not updated to $next: notifications are not allowed")
                return
            }
            runCatching {
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notificationFor(context, next))
            }.onFailure { Diag.log(TAG, "the sign-in notification could not be updated to $next: ${it.message}") }
        }

        fun end(context: Context) {
            cancelRequest = null
            val intent = Intent(context, GooglePhotosKeepAliveService::class.java)
            runCatching {
                book.hold(false, start = { ContextCompat.startForegroundService(context, intent) }, stop = {
                    context.stopService(intent)
                })
            }.onFailure { Diag.warn(TAG, "dewidebug could not stop the Google Photos hold", it) }
        }
    }
}

internal class AndroidPickKeepAlive(private val context: Context) : PickKeepAlive {
    private val app = context.applicationContext
    private val foreground = ForegroundTrail()

    override fun begin(onCancel: () -> Unit) {
        Diag.log(GooglePhotosKeepAliveService.TAG, "dewidebug a pick started; holding the process open for it")
        (app as? Application)?.registerActivityLifecycleCallbacks(foreground)
        GooglePhotosKeepAliveService.begin(app, onCancel)
    }

    override fun update(phase: PickPhase) {
        Diag.log(GooglePhotosKeepAliveService.TAG, "the pick moved to $phase; ${foreground.words()}")
        GooglePhotosKeepAliveService.update(app, phase)
    }

    override fun end(why: String) {
        Diag.log(GooglePhotosKeepAliveService.TAG, "dewidebug the pick ended ($why); ${foreground.words()}")
        (app as? Application)?.unregisterActivityLifecycleCallbacks(foreground)
        GooglePhotosKeepAliveService.end(app)
    }

    private class ForegroundTrail : Application.ActivityLifecycleCallbacks {
        @Volatile
        private var started = 1

        fun words(): String = if (started > 0) "the app is in front" else "the app is in the background"

        override fun onActivityStarted(activity: Activity) {
            started++
            Diag.log(GooglePhotosKeepAliveService.TAG, "the app came to the front while a pick was running")
        }

        override fun onActivityStopped(activity: Activity) {
            started = (started - 1).coerceAtLeast(0)
            if (started == 0) {
                Diag.log(
                    GooglePhotosKeepAliveService.TAG,
                    "the app went to the background while a pick was running",
                )
            }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
