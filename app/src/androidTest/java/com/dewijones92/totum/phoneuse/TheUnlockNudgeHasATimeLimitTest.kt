package com.dewijones92.totum.phoneuse

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TheUnlockNudgeHasATimeLimitTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val nudges = UnlockNudgeNotifications(context)

    @After
    fun tidy() = nudges.cancel()

    @Test
    fun itIsPostedWithAndroidsOwnTimeLimitOfNinetySeconds() {
        nudges.show(NudgeRequest(sinceLastMs = 180_000, unlocksToday = 14, shownAt = System.currentTimeMillis()))

        val posted = waitForIt()
        assertNotNull("the nudge was posted", posted)
        assertEquals(90_000L, posted?.timeoutAfter)
    }

    private fun waitForIt() = (1..TRIES).firstNotNullOfOrNull {
        manager.activeNotifications.firstOrNull { it.id == UnlockNudgeNotifications.NOTIFICATION_ID }?.notification
            ?: null.also { Thread.sleep(POLL_MS) }
    }

    private companion object {
        const val TRIES = 50
        const val POLL_MS = 100L
    }
}
