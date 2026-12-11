package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PlaybackNotificationButtonsTest {

    private val shown = PlaybackNotificationButton.entries.map { it.action }

    @Test
    fun `the playback notification offers no queue actions, the playing item is always queued`() {
        assertFalse("Add to queue", ItemAction.ADD_TO_QUEUE in shown)
        assertFalse("Play next", ItemAction.PLAY_NEXT in shown)
    }

    @Test
    fun `the playback notification offers Save this moment and Download, in that order`() {
        assertEquals(listOf(ItemAction.SAVE_MOMENT, ItemAction.DOWNLOAD), shown)
    }
}
