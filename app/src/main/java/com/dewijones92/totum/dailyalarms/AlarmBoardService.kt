package com.dewijones92.totum.dailyalarms

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.IBinder
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.LogOnChange
import com.dewijones92.totum.reminders.kit.ForegroundKind
import com.dewijones92.totum.reminders.kit.LiveUpdate
import com.dewijones92.totum.reminders.kit.PinnedChannel
import com.dewijones92.totum.reminders.kit.startForegroundTyped

class AlarmBoardService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    private var letters = 0f

    override fun onCreate() {
        super.onCreate()
        running = true
        letters = resources.configuration.fontScale
    }

    /** How many buttons fit depends on the size of the letters, so the pinned board is made again for a new one. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val before = letters
        letters = newConfig.fontScale
        val board = latest?.takeIf { letters != before } ?: return
        Diag.log(TAG, "dewidebug dailyalarm board made again: the letters went from $before to $letters")
        getSystemService(NotificationManager::class.java)
            .notify(DailyAlarmNotifications.BOARD_ID, DailyAlarmNotifications(this).board(board))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val board = latest ?: (application as TotumApplication).container.dailyAlarms.board()
        val notification = DailyAlarmNotifications(this).board(board)
        val pinned = runCatching {
            startForegroundTyped(
                DailyAlarmNotifications.BOARD_ID,
                notification,
                ForegroundKind.SYSTEM_EXEMPTED,
                TAG,
            )
        }.onFailure {
            Diag.warn(TAG, "dewidebug dailyalarm board could not be pinned; posting it unpinned", it)
            getSystemService(NotificationManager::class.java).notify(DailyAlarmNotifications.BOARD_ID, notification)
        }.isSuccess
        refused = !pinned
        Diag.log(
            TAG,
            "dewidebug dailyalarm board pinned=$pinned ${LiveUpdate.describe(this, notification)} " +
                PinnedChannel.describe(this, DailyAlarmNotifications.BOARD_CHANNEL),
        )
        return if (pinned) START_STICKY else stop("could not go foreground")
    }

    private fun stop(reason: String): Int {
        Diag.log(TAG, "dewidebug dailyalarm board service stopping: $reason")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        private const val TAG = DailyAlarmController.TAG
        private const val BOARD_KEY = "board"

        @Volatile
        private var running = false

        @Volatile
        var refused = false
            private set

        @Volatile
        private var latest: AlarmBoard? = null

        private val changes = LogOnChange(TAG)

        private var leftoversCleared = false

        fun reconcile(context: Context, board: AlarmBoard) {
            latest = board
            val notifications = DailyAlarmNotifications(context)
            if (!leftoversCleared) {
                leftoversCleared = true
                board.rows.forEach { notifications.hideSet(it.alarmId) }
            }
            logBoard(board)
            if (running) {
                context.getSystemService(NotificationManager::class.java)
                    .notify(DailyAlarmNotifications.BOARD_ID, notifications.board(board))
                return
            }
            runCatching {
                context.startForegroundService(Intent(context, AlarmBoardService::class.java))
            }.onFailure {
                refused = true
                Diag.warn(TAG, "dewidebug dailyalarm board service refused; posting the board unpinned", it)
                context.getSystemService(NotificationManager::class.java)
                    .notify(DailyAlarmNotifications.BOARD_ID, notifications.board(board))
            }
        }

        internal fun logBoard(board: AlarmBoard) {
            val next = board.nextToRing?.let { "${it.label} ${it.time}" } ?: "none"
            val rows = board.rows.joinToString(" | ") { "${it.time} ${it.label} ${it.date} ${it.status}" }
            val line = "heading=${board.heading} next=$next refreshAt=${board.refreshAt} " +
                "workApps=${board.workApps} rows=$rows"
            changes.log(BOARD_KEY, line, "dewidebug dailyalarm board $line")
        }
    }
}
