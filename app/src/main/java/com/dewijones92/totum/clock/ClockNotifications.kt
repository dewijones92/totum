package com.dewijones92.totum.clock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import com.dewijones92.totum.R
import com.dewijones92.totum.notifications.NoticeKey
import com.dewijones92.totum.notifications.NoticeKind
import com.dewijones92.totum.notifications.clear
import com.dewijones92.totum.notifications.post
import com.dewijones92.totum.reminders.kit.LiveUpdate
import java.time.Instant

class ClockNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val shown = mutableMapOf<NoticeKey, Any>()

    fun reconcile(scene: ClockScene) {
        ensureChannels()
        val wanted = scene.memory.timers.filterNot { it.id in scene.sounding }.associateBy { it.noticeKey }
        val here = manager.activeNotifications.mapNotNull { it.tag }.toSet()
        val gone = shown.keys + scene.memory.timers.flatMap { listOf(goingKey(it.id), endedKey(it.id)) } - wanted.keys
        gone.filter { it in shown || it.tag in here }.forEach {
            manager.clear(it)
            shown.remove(it)
        }
        wanted.forEach { (key, timer) ->
            val looks = Triple(timer, scene.locked, scene.now.bootWallMs / WALL_STEP_MS)
            if (shown[key] != looks || (key.tag !in here && !timer.ended)) {
                manager.post(key, if (timer.ended) ended(timer) else going(timer, scene))
                shown[key] = looks
            }
        }
    }

    fun sounding(timers: List<ClockTimer>, locked: Boolean, inFront: Boolean): Notification {
        ensureChannels()
        val first = timers.firstOrNull()
        val screen = ClockActivity.pending(context, first?.let { BigOf.Timer(it.id) })
        val names = timers.joinToString(" · ") { context.resources.title(it.face, it.lengthMs) }
        return Notification.Builder(context, if (inFront) GOING else ENDED)
            .setSmallIcon(icon())
            .setContentTitle(context.getString(R.string.clock_time_is_up))
            .setContentText(names)
            .setStyle(Notification.BigTextStyle().bigText(names))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(screen)
            .apply {
                if (!inFront) setFullScreenIntent(screen, true)
                if (!locked && first != null && timers.size == 1) {
                    addAction(action(R.string.clock_done, ClockReceiver.DONE, first.id))
                    addAction(action(R.string.clock_add_minute, ClockReceiver.ADD, first.id))
                }
            }
            .build()
    }

    private fun going(timer: ClockTimer, scene: ClockScene): Notification {
        val left = timer.leftMs(scene.now)
        val endsAt = timer.endsAtWallMs(scene.now)
        val goesOnIn = timer.goesOnInMs(scene.now)
        val builder = builderFor(timer, GOING).setOngoing(true).setOnlyAlertOnce(true)
        if (timer.running) {
            builder.setContentText(context.getString(R.string.clock_ends_at, context.atTime(endsAt)))
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
            LiveUpdate.apply(builder, Instant.ofEpochMilli(endsAt), chipText = null)
        } else if (goesOnIn != null) {
            val at = context.atTime(scene.now.wallMs + goesOnIn)
            builder.setContentText(context.getString(R.string.clock_goes_on_at, at, countdownDigits(left)))
                .setShowWhen(false)
        } else {
            builder.setContentText(context.getString(R.string.clock_paused_left, countdownDigits(left)))
                .setShowWhen(false)
        }
        if (scene.locked) {
            builder.setSubText(context.getString(R.string.clock_locked_short))
        } else {
            timer.askedBy?.let { builder.setSubText(context.getString(R.string.clock_asked_by, it)) }
            if (timer.running) {
                builder.addAction(action(R.string.clock_pause, ClockReceiver.PAUSE, timer.id))
            } else {
                builder.addAction(action(R.string.clock_go_on, ClockReceiver.GO_ON, timer.id))
            }
            builder.addAction(action(R.string.clock_add_minute, ClockReceiver.ADD, timer.id))
        }
        return builder.build()
    }

    fun wentOn(timer: ClockTimer?): Notification {
        ensureChannels()
        return Notification.Builder(context, GOING)
            .setSmallIcon(icon())
            .setContentTitle(timer?.let { context.resources.title(it.face, it.lengthMs) }.orEmpty())
            .setContentText(context.getString(R.string.clock_goes_on_now))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(ClockActivity.pending(context, timer?.let { BigOf.Timer(it.id) }))
            .build()
    }

    private fun ended(timer: ClockTimer): Notification = builderFor(timer, GOING)
        .setContentText(context.endedWords(timer.state as TimerState.Ended))
        .setShowWhen(false)
        .setOnlyAlertOnce(true)
        .setDeleteIntent(ClockReceiver.pending(context, ClockReceiver.DONE, timer.id))
        .build()

    private fun builderFor(timer: ClockTimer, channel: String) = Notification.Builder(context, channel)
        .setSmallIcon(icon())
        .setContentTitle(context.resources.title(timer.face, timer.lengthMs))
        .setCategory(Notification.CATEGORY_STOPWATCH)
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setContentIntent(ClockActivity.pending(context, BigOf.Timer(timer.id)))

    private fun action(words: Int, action: String, timerId: String): Notification.Action {
        val pending: PendingIntent = ClockReceiver.pending(context, action, timerId)
        return Notification.Action.Builder(icon(), context.getString(words), pending).build()
    }

    private fun icon(): Icon = Icon.createWithResource(context, R.drawable.ic_clock)

    private fun ensureChannels() {
        manager.createNotificationChannel(
            channel(GOING, R.string.clock_channel_going, NotificationManager.IMPORTANCE_LOW),
        )
        manager.createNotificationChannel(
            channel(ENDED, R.string.clock_channel_ended, NotificationManager.IMPORTANCE_HIGH),
        )
    }

    private fun channel(id: String, name: Int, importance: Int) =
        NotificationChannel(id, context.getString(name), importance).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

    companion object {
        const val GOING = "clock_going"
        const val ENDED = "clock_ended"
        const val SOUNDING_ID = 7395
        private const val WALL_STEP_MS = 1_000L

        internal fun goingKey(timerId: String) = NoticeKey(NoticeKind.TIMER_GOING, timerId)

        internal fun endedKey(timerId: String) = NoticeKey(NoticeKind.TIMER_ENDED, timerId)

        private val ClockTimer.noticeKey: NoticeKey get() = if (ended) endedKey(id) else goingKey(id)
    }
}
