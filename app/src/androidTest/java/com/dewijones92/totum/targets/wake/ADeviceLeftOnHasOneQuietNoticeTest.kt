package com.dewijones92.totum.targets.wake

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.notifications.NoticeKey
import com.dewijones92.totum.notifications.NoticeKind
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.ui.TestShots
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** With the real app, which has no home server here: so the switch off is really asked for, and fails. */
class ADeviceLeftOnHasOneQuietNoticeTest {

    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val notice = WokenNotice(context)
    private val key = NoticeKey(NoticeKind.WOKEN_DEVICE, ID)

    @After
    fun tidy() {
        PhoneInHand.shell("cmd statusbar collapse")
        notice.clear(ID)
    }

    private fun shown(): List<Notification> =
        manager.activeNotifications.filter { it.tag == key.tag }.map { it.notification }

    private fun Notification.says(what: String) = extras.getCharSequence(what)?.toString()

    @Test
    fun itsButtonSwitchesTheDeviceOffAndTheSameNoticeSaysWhatCameOfIt() {
        repeat(2) { notice.stillOn(ID, "The living room TV") }
        assertTrue("no notice came", PhoneInHand.eventually { shown().isNotEmpty() })
        val first = shown().single()
        assertEquals("💡 The living room TV is still on", first.says(Notification.EXTRA_TITLE))
        assertEquals(NotificationManager.IMPORTANCE_LOW, manager.getNotificationChannel(first.channelId).importance)
        PhoneInHand.shell("cmd statusbar expand-notifications")
        TestShots.take("woken-notice")

        first.actions.single().actionIntent.send()

        val answered = PhoneInHand.eventually(ANSWERED_WITHIN_MS) {
            shown().singleOrNull()?.says(Notification.EXTRA_TEXT)?.contains("No home server set") == true
        }
        assertTrue("the notice does not say what came of it: ${shown().map { it.extras }}", answered)
        assertEquals("the way to try again stays", 1, shown().single().actions.size)
    }

    private companion object {
        const val ID = "a-tv-of-this-test"
        const val ANSWERED_WITHIN_MS = 60_000L
    }
}
