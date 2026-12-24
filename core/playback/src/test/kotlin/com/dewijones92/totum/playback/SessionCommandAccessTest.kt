package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionCommandAccessTest {

    private val shown = listOf(
        ACTION_QUEUE_PREVIOUS,
        ACTION_QUEUE_NEXT,
        ACTION_SWITCH_LISTENING,
        ACTION_ITEM_SAVE_MOMENT,
        ACTION_ITEM_DOWNLOAD,
    )

    @Test
    fun `a controller outside the app gets the five button commands and no others`() {
        assertEquals(shown.toSet(), SessionCommandAccess.commandsFor(isTheApp = false))
    }

    @Test
    fun `the app gets every command, the buttons included`() {
        val all = SessionCommandAccess.commandsFor(isTheApp = true)

        assertTrue(all.containsAll(shown))
        assertTrue(all.containsAll(SessionCommandAccess.appOnly))
        assertTrue(all.containsAll(ItemAction.entries.map { it.command }))
    }

    @Test
    fun `no command is both a button and the app's own`() {
        assertEquals(emptySet<String>(), SessionCommandAccess.buttons intersect SessionCommandAccess.appOnly)
    }

    @Test
    fun `queueing the playing item is no button, so it stays with the app`() {
        assertTrue(ACTION_ITEM_ADD_TO_QUEUE in SessionCommandAccess.appOnly)
        assertTrue(ACTION_ITEM_PLAY_NEXT in SessionCommandAccess.appOnly)
    }
}
