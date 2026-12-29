package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A player that offered it and had no code for it let the app believe that an item waited there. */
class APlayerThatTakesNoNextItemSaysSoTest {

    private val sources = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }
        .associate { it.name to it.readText() }

    @Test
    fun `only a player that holds the next item offers to take one`() {
        assertTrue(Player.COMMAND_CHANGE_MEDIA_ITEMS in farCommandIds(holdsTheNext = true))
        assertFalse(Player.COMMAND_CHANGE_MEDIA_ITEMS in farCommandIds(holdsTheNext = false))
    }

    @Test
    fun `every player of our own leaves that offer to its type`() {
        val offers = sources.filterValues { "COMMAND_CHANGE_MEDIA_ITEMS" in it }.keys

        assertEquals(
            "FarPlayer offers it by type, the controller asks for it, and one list keeps other apps from it",
            setOf("FarPlayer.kt", "Media3PlaybackController.kt", "ControllerAccess.kt"),
            offers,
        )
        assertEquals(
            "a new player for something far away is a FarPlayer; the mirror of the Pi's queue offers no such command",
            setOf("FarPlayer.kt", "RemoteTargetPlayer.kt"),
            sources.filterValues { Regex(""":\s*SimpleBasePlayer\(""") in it }.keys,
        )
    }

    @Test
    fun `nothing is called armed before the player was asked whether it takes a next one`() {
        val arming = sources.getValue("Media3PlaybackController.kt").substringAfter("override fun armNext(")

        assertTrue(arming.indexOf("COMMAND_CHANGE_MEDIA_ITEMS") in 0 until arming.indexOf("nextInLine.arm("))
    }
}
