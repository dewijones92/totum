package com.dewijones92.totum.tv

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.dewijones92.totum.playback.cast.tv.dlna.Sender

internal class TvNotes(private val context: Context) {
    private val notes = NotificationManagerCompat.from(context)

    fun ready(): Notification = note(QUIET, NotificationManagerCompat.IMPORTANCE_MIN, R.string.note_ready)
        .setOngoing(true)
        .build()

    @SuppressLint("MissingPermission")
    fun couldNotOpen() {
        val note = note(LOUD, NotificationManagerCompat.IMPORTANCE_HIGH, R.string.note_could_not_open)
        if (notes.areNotificationsEnabled()) notes.notify(COULD_NOT_OPEN, note.setAutoCancel(true).build())
    }

    @SuppressLint("MissingPermission")
    fun asks(sender: Sender?) {
        if (sender == null) return notes.cancel(ASKS)
        val note = note(ASKED, NotificationManagerCompat.IMPORTANCE_HIGH, R.string.note_asks)
        if (notes.areNotificationsEnabled()) notes.notify(ASKS, note.setAutoCancel(true).build())
    }

    fun opened() {
        notes.cancel(COULD_NOT_OPEN)
        notes.cancel(ASKS)
    }

    private fun note(channel: String, importance: Int, words: Int): NotificationCompat.Builder {
        notes.createNotificationChannel(
            NotificationChannelCompat.Builder(channel, importance).setName(context.getString(words)).build(),
        )
        val opens = Intent(context, TvActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.tv_icon)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(words))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(words)))
            .setContentIntent(PendingIntent.getActivity(context, 0, opens, PendingIntent.FLAG_IMMUTABLE))
    }

    companion object {
        const val READY = 1
        private const val COULD_NOT_OPEN = 2
        private const val ASKS = 3
        private const val QUIET = "ready"
        private const val LOUD = "could-not-open"
        private const val ASKED = "asks"
    }
}
