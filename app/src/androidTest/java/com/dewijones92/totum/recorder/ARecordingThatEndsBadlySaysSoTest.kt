package com.dewijones92.totum.recorder

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ARecordingThatEndsBadlySaysSoTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val notifications = RecorderNotifications(context)
    private val video = "content://com.dewijones92.totum.test/none".toUri()

    @After
    fun tidy() = manager.cancel(RecorderNotifications.RESULT_ID)

    private fun posted(title: Int): Notification {
        val wanted = context.getString(title)
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            manager.activeNotifications
                .firstOrNull { it.id == RecorderNotifications.RESULT_ID && it.words("android.title") == wanted }
                ?.let { return it.notification }
            Thread.sleep(POLL_MS)
        }
        throw AssertionError("\"$wanted\" was not posted")
    }

    private fun android.service.notification.StatusBarNotification.words(key: String) =
        notification.extras.getCharSequence(key)?.toString()

    private fun Notification.whole() = extras.getCharSequence("android.bigText").toString()

    @Test
    fun oneThatFilledThePhoneIsSavedAndSaysWhyItStopped() {
        notifications.saved(video, "a.mp4", durationMs = 65_000, bytes = 1_000_000, StoppedItself.NO_ROOM)

        val lines = posted(R.string.recorder_saved_title).whole().lines()

        assertEquals(context.getString(R.string.recorder_stopped_no_room), lines.first())
        assertTrue(lines.last(), "01:05" in lines.last())
    }

    @Test
    fun oneThatWasLostSaysHowMuchAndWhy() {
        notifications.lost(durationMs = 600_000, why = "the file is empty")

        val said = posted(R.string.recorder_failed_title).whole()

        assertTrue(said, "10:00" in said && "the file is empty" in said)
    }

    @Test
    fun oneThatStoppedByItselfAndWasLostSaysBoth() {
        notifications.lost(durationMs = 600_000, why = "the file is empty", StoppedItself.COULD_NOT_GO_ON)

        val lines = posted(R.string.recorder_failed_title).whole().lines()

        assertEquals(context.getString(R.string.recorder_stopped_could_not_go_on), lines.first())
        assertTrue(lines.last(), "10:00" in lines.last())
    }

    private companion object {
        const val WAIT_MS = 5_000L
        const val POLL_MS = 50L
    }
}
