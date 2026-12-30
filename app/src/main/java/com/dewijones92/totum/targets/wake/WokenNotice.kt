package com.dewijones92.totum.targets.wake

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.notifications.NoticeKey
import com.dewijones92.totum.notifications.NoticeKind
import com.dewijones92.totum.notifications.clear
import com.dewijones92.totum.notifications.post
import java.util.concurrent.TimeUnit

internal class ContextWakeWords(private val context: Context) : WakeWords {
    override fun nobodyToAsk(device: String): String = context.getString(R.string.wake_nobody_to_ask, device)

    override fun notWithAChild(device: String): String = context.getString(R.string.wake_not_with_a_child, device)
}

/** Looks once, some minutes after a wake from away, also when the app is long gone by then. */
internal class WorkManagerLaterLook(private val context: Context) : LaterLook {
    override fun lookLater(woken: Woken) {
        val work = OneTimeWorkRequestBuilder<WokenLookWorker>()
            .setConstraints(NEEDS_THE_NET)
            .setInitialDelay(WayBack.SHOWN_FOR_MS, TimeUnit.MILLISECONDS)
            .setInputData(about(woken.id, woken.label))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(nameOf(woken.id), ExistingWorkPolicy.REPLACE, work)
    }

    override fun notNeeded(id: String) {
        WorkManager.getInstance(context).cancelUniqueWork(nameOf(id))
        clearNotice(id)
    }

    override fun clearNotice(id: String) = WokenNotice(context).clear(id)

    private fun nameOf(id: String) = "woken:$id"
}

class WokenLookWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val (id, label) = inputData.device() ?: return Result.failure()
        val onFor = (applicationContext as TotumApplication).container.targets.whatItIsOnFor(id)
        Diag.log(TAG, "$id: looked at some minutes after it was woken from away: on for ${onFor ?: "not known"}")
        if (onFor == null && runAttemptCount < LOOKS_AT_MOST - 1) return Result.retry()
        if (onFor == OnFor.NOTHING) WokenNotice(applicationContext).stillOn(id, label)
        return Result.success()
    }

    private companion object {
        const val LOOKS_AT_MOST = 3
    }
}

/** A receiver may work for some seconds only, and a switch off can take a minute. */
class SwitchOffWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val (id, label) = inputData.device() ?: return Result.failure()
        val tappedMsAgo = System.currentTimeMillis() - inputData.getLong(TAPPED_AT, 0)
        val targets = (applicationContext as TotumApplication).container.targets
        val notice = WokenNotice(applicationContext)
        when (val came = targets.switchOffFromItsNotice(id, tappedMsAgo)) {
            OffFromTheNotice.Off -> notice.off(id, label)
            is OffFromTheNotice.NotOff -> notice.notOff(id, label, came.why)
            OffFromTheNotice.InUse -> notice.inUse(id, label)
            OffFromTheNotice.AskAgain -> notice.stillOn(id, label)
        }
        return Result.success()
    }
}

class SwitchOffReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(ID) ?: return Diag.warn(TAG, "a switch off for no device was ignored")
        val label = intent.getStringExtra(LABEL) ?: id
        Diag.log(TAG, "$id: switch off tapped on its notification")
        WokenNotice(context).switchingOff(id, label)
        val work = OneTimeWorkRequestBuilder<SwitchOffWorker>()
            .setConstraints(NEEDS_THE_NET)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(about(id, label, tappedAtMs = System.currentTimeMillis()))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("switch-off:$id", ExistingWorkPolicy.KEEP, work)
    }
}

/** One quiet notification for each device that was woken from away and is on for nothing. */
internal class WokenNotice(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun stillOn(id: String, label: String) = show(id) {
        setContentTitle(context.getString(R.string.woken_notice_title, label))
        setContentText(context.getString(R.string.woken_notice_text))
        addAction(0, context.getString(R.string.woken_notice_off), offIntent(id, label))
    }

    fun switchingOff(id: String, label: String) = show(id) {
        setContentTitle(context.getString(R.string.ops_switch_off_target, label))
        setProgress(0, 0, true)
        setTimeoutAfter(A_TAP_COUNTS_FOR_MS)
    }

    fun off(id: String, label: String) = show(id) {
        setContentTitle(context.resources.getQuantityString(R.plurals.ops_switch_off_done, 1, 1, label))
        setTimeoutAfter(SAID_FOR_MS)
    }

    fun notOff(id: String, label: String, why: String) = show(id) {
        setContentTitle(context.getString(R.string.woken_notice_title, label))
        setContentText(why)
        setStyle(NotificationCompat.BigTextStyle().bigText(why))
        addAction(0, context.getString(R.string.woken_notice_off), offIntent(id, label))
    }

    fun inUse(id: String, label: String) = show(id) {
        setContentTitle(context.getString(R.string.woken_notice_title, label))
        setContentText(context.getString(R.string.woken_notice_in_use))
    }

    fun clear(id: String) = manager.clear(keyOf(id))

    private fun show(id: String, fill: NotificationCompat.Builder.() -> Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return Diag.log(TAG, "$id: no notification, they are not allowed")
        }
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.woken_channel))
                .build(),
        )
        val open = PendingIntent.getActivity(
            context,
            NoticeKind.WOKEN_DEVICE.code,
            keyOf(id).identify(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notice = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_new_content)
            .setContentIntent(open)
            .setSilent(true)
            .setAutoCancel(true)
            .apply(fill)
            .build()
        runCatching { manager.post(keyOf(id), notice) }
            .onFailure { Diag.warn(TAG, "$id: the notification could not be posted", it) }
    }

    private fun keyOf(id: String) = NoticeKey(NoticeKind.WOKEN_DEVICE, id)

    private fun offIntent(id: String, label: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        NoticeKind.WOKEN_OFF.code,
        NoticeKey(NoticeKind.WOKEN_OFF, id).identify(
            Intent(context, SwitchOffReceiver::class.java).putExtra(ID, id).putExtra(LABEL, label),
        ),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private companion object {
        const val CHANNEL = "woken_devices"
        const val SAID_FOR_MS = 60_000L
    }
}

private val NEEDS_THE_NET = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

private fun about(id: String, label: String, tappedAtMs: Long = 0): Data =
    Data.Builder().putString(ID, id).putString(LABEL, label).putLong(TAPPED_AT, tappedAtMs).build()

private fun Data.device(): Pair<String, String>? = getString(ID)?.let { it to (getString(LABEL) ?: it) }

private const val ID = "id"
private const val LABEL = "label"
private const val TAPPED_AT = "tappedAt"
private const val TAG = "wake"
