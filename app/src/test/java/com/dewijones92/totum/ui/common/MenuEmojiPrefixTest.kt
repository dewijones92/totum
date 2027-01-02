package com.dewijones92.totum.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MenuEmojiPrefixTest {

    private fun readStrings(): Map<String, String> {
        val pattern = Regex("""<string name="([^"]+)">([^<]+)</string>""")
        return File("src/main/res/values").walkTopDown()
            .filter { it.isFile && it.extension == "xml" }
            .flatMap { file -> pattern.findAll(file.readText()).map { it.groupValues[1] to it.groupValues[2] } }
            .toMap()
    }

    @Test
    fun `every pin, recently, queue group, sleep timer and overflow menu label starts with an emoji`() {
        val strings = readStrings()
        val expected = listOf(
            "pin_menu_play",
            "pin_menu_shuffle",
            "pin_menu_radio",
            "pin_menu_discover",
            "pin_menu_go_album",
            "pin_menu_go_artist",
            "pin_menu_go_playlist",
            "pin_menu_go_source",
            "pin_menu_seed",
            "pin_menu_save",
            "pin_menu_follow",
            "pin_menu_shuffle_songs",
            "pin_menu_artist_radio",
            "pin_menu_restart_radio",
            "pin_menu_restart_discover",
            "pin_menu_shuffle_again",
            "pin_menu_forget",
            "pin_pin",
            "pin_unpin",
            "pin_rearrange",
            "pin_home",
            "pin_home_locked",
            "queue_play_next",
            "queue_add",
            "queue_move_to_top",
            "queue_move_to_bottom",
            "queue_group_shuffle",
            "queue_group_sort",
            "queue_group_pull_new",
            "queue_group_download",
            "queue_group_stop_download",
            "queue_group_download_pick",
            "queue_group_select",
            "queue_group_start_again",
            "queue_remove_group",
            "share_list",
            "send_to_phone",
            "playlist_rename",
            "playlist_delete",
            "groups_rename",
            "group_delete",
            "sleep_after_item",
            "sleep_end_of_chapter",
            "sleep_end_of_group",
            "sleep_timer_minutes",
            "bedtime_menu_settings",
            "why_playing_title",
            "screen_play_on",
            "screen_back_to_phone",
            "photo_screen_pick",
            "target_colour_reset",
        )

        val missing = expected.filter { key ->
            val value = strings[key]
            assertNotNull("missing string resource $key", value)
            !value!!.startsWithEmoji()
        }

        assertEquals("menu labels missing a leading emoji", emptyList<String>(), missing)
    }

    @Test
    fun `spoken TalkBack pin labels stay emoji-free per ADR 43`() {
        val strings = readStrings()
        val pin = strings["pin_pin_spoken"]
        val unpin = strings["pin_unpin_spoken"]

        assertTrue("missing pin_pin_spoken", !pin.isNullOrBlank())
        assertTrue("missing pin_unpin_spoken", !unpin.isNullOrBlank())
        assertFalse("spoken pin label must not start with an emoji", pin!!.startsWithEmoji())
        assertFalse("spoken unpin label must not start with an emoji", unpin!!.startsWithEmoji())
    }
}
