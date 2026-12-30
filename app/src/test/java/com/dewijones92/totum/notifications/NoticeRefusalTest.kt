package com.dewijones92.totum.notifications

import androidx.core.app.NotificationManagerCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoticeRefusalTest {

    @Test
    fun `what Android refuses is told apart, and a kind that was never posted is not refused`() {
        val default = NotificationManagerCompat.IMPORTANCE_DEFAULT
        val none = NotificationManagerCompat.IMPORTANCE_NONE

        assertNull(noticeRefusal(appMayNotify = true, importance = default))
        assertNull("no channel yet", noticeRefusal(appMayNotify = true, importance = null))
        assertEquals(NoticeRefusal.THIS_KIND, noticeRefusal(appMayNotify = true, importance = none))
        assertEquals(NoticeRefusal.ALL_OF_THEM, noticeRefusal(appMayNotify = false, importance = default))
        assertEquals("the wider one first", NoticeRefusal.ALL_OF_THEM, noticeRefusal(false, none))
    }
}
