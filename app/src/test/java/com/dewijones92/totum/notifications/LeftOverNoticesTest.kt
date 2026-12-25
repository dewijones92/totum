package com.dewijones92.totum.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeftOverNoticesTest {

    private val update = PostedNotice(
        tag = null,
        id = 7_800_001,
        channelId = DownloadNotifications.CHANNEL_ID,
        ongoing = true,
        postedAtMs = 1_000,
    )

    @Test
    fun `a progress notice from before this run is left over, whatever its number`() {
        assertTrue(update.isLeftOver(startedAtMs = 2_000))
        assertTrue(update.copy(tag = "home-notice:A film", id = 7_900_003).isLeftOver(startedAtMs = 2_000))
        assertTrue("from before notices had tags", update.copy(id = 3_005).isLeftOver(startedAtMs = 2_000))
    }

    @Test
    fun `what this run posted, what can be swiped and other channels are left alone`() {
        assertFalse(update.copy(postedAtMs = 2_000).isLeftOver(startedAtMs = 2_000))
        assertFalse(update.copy(ongoing = false).isLeftOver(startedAtMs = 2_000))
        assertFalse(update.copy(channelId = "dailyalarm_board_v2").isLeftOver(startedAtMs = 2_000))
    }

    @Test
    fun `only a copy to the Pi has a name to say it was cut off`() {
        val key = NoticeKey(NoticeKind.HOME_NOTICE, "Part 2: the end")

        assertEquals("Part 2: the end", update.copy(tag = key.tag, id = key.id).copyBeingSent)
        assertEquals(null, update.copyBeingSent)
        assertEquals(null, update.copy(tag = "download-running:abc", id = 7_900_002).copyBeingSent)
    }
}
