package com.dewijones92.totum.notifications

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.downloads.home.HomeNotifications
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ACopyCutOffByTheAppClosingSaysSoTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val key = NoticeKey(NoticeKind.HOME_NOTICE, "A film being sent")

    @After
    fun tidy() = NotificationManagerCompat.from(context).clear(key)

    @Test
    fun theStuckProgressNoticeBecomesOneThatSaysItStopped() {
        HomeNotifications(context).uploading(key.key, percent = 40)
        assertNotNull("the copy never showed itself", waitFor { it.isOngoing })

        endWhatTheLastRunLeftGoing(context, startedAtMs = System.currentTimeMillis() + A_MOMENT_MS)

        val ended = waitFor { !it.isOngoing }
        assertEquals(
            context.getString(R.string.home_notice_cut_off, key.key),
            ended?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
        )
    }

    private val Notification.isOngoing: Boolean get() = flags and Notification.FLAG_ONGOING_EVENT != 0

    private fun waitFor(wanted: (Notification) -> Boolean): Notification? {
        val manager = context.getSystemService(NotificationManager::class.java)
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            manager.activeNotifications.firstOrNull { it.tag == key.tag && wanted(it.notification) }
                ?.let { return it.notification }
            Thread.sleep(POLL_MS)
        }
        return null
    }

    private companion object {
        const val A_MOMENT_MS = 1_000L
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 100L
    }
}
