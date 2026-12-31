package com.dewijones92.totum.ui.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MenuEmojiStringsTest {

    private val valuesDir = File("src/main/res/values")

    private val stringsByName: Map<String, String> by lazy {
        val pattern = Regex("""<string\s+name="([^"]+)"[^>]*>([^<]*)</string>""")
        buildMap {
            valuesDir.listFiles { file -> file.extension == "xml" }.orEmpty().forEach { file ->
                pattern.findAll(file.readText()).forEach { match ->
                    put(match.groupValues[1], match.groupValues[2])
                }
            }
        }
    }

    private val pluralsByName: Map<String, List<String>> by lazy {
        val blockPattern = Regex("""<plurals\s+name="([^"]+)"[^>]*>(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL)
        val itemPattern = Regex("""<item\s+quantity="[^"]+">([^<]*)</item>""")
        buildMap {
            valuesDir.listFiles { file -> file.extension == "xml" }.orEmpty().forEach { file ->
                blockPattern.findAll(file.readText()).forEach { match ->
                    val items = itemPattern.findAll(match.groupValues[2]).map { it.groupValues[1] }.toList()
                    put(match.groupValues[1], items)
                }
            }
        }
    }

    @Test
    fun everyQueueGroupAndShuffleMenuActionStartsWithAnEmoji() {
        QUEUE_GROUP_AND_SHUFFLE_STRINGS.forEach { name ->
            val value = requireNotNull(stringsByName[name]) { "missing string resource $name" }
            assertTrue("$name should start with an emoji, got: $value", value.startsWithEmoji())
        }
        QUEUE_GROUP_PLURALS.forEach { name ->
            val items = requireNotNull(pluralsByName[name]) { "missing plurals resource $name" }
            assertTrue("plurals $name should not be empty", items.isNotEmpty())
            items.forEach { value ->
                assertTrue("$name item should start with an emoji, got: $value", value.startsWithEmoji())
            }
        }
    }

    @Test
    fun everyItemSheetPinAndDropdownMenuActionStartsWithAnEmoji() {
        SIBLING_MENU_ACTION_STRINGS.forEach { name ->
            val value = requireNotNull(stringsByName[name]) { "missing string resource $name" }
            assertTrue("$name should start with an emoji, got: $value", value.startsWithEmoji())
        }
    }

    @Test
    fun descriptionsAndSpokenLabelsCarryNoEmoji() {
        PLAIN_ACCESSIBILITY_STRINGS.forEach { name ->
            val value = requireNotNull(stringsByName[name]) { "missing string resource $name" }
            assertFalse("$name must stay plain (ADR 43), got: $value", value.startsWithEmoji())
        }
    }

    private companion object {
        val QUEUE_GROUP_AND_SHUFFLE_STRINGS = listOf(
            "queue_play_next",
            "queue_move_to_top",
            "queue_move_to_bottom",
            "queue_group_shuffle",
            "queue_group_sort",
            "queue_group_pull_new",
            "queue_group_download",
            "queue_group_stop_download",
            "queue_group_download_pick",
            "share_list",
            "send_to_phone",
            "queue_group_select",
            "queue_group_start_again",
            "queue_remove_group",
            "queue_shuffle_up_next",
            "queue_shuffle_groups",
            "sort_and_filter",
            "queue_put_in_order",
            "queue_collapse_all",
            "queue_expand_all",
            "target_send_to",
            "switch_to_music",
            "switch_to_talk",
            "explore_toggle",
            "queue_clear_all",
            "ask_action",
            "queue_row_group_menu",
        )

        val QUEUE_GROUP_PLURALS = listOf(
            "queue_group_home_ahead",
            "queue_group_home_ahead_stop",
        )

        val SIBLING_MENU_ACTION_STRINGS = listOf(
            "queue_play_instead",
            "play_on_item",
            "queue_add",
            "playlist_add_to",
            "playlist_remove_from",
            "queue_remove",
            "queue_peek",
            "music_start_radio",
            "music_start_discover",
            "star",
            "unstar",
            "star_all",
            "unstar_all",
            "not_for_me",
            "share_item",
            "copy_link",
            "pin_pin",
            "pin_unpin",
            "pin_rearrange",
            "pin_home",
            "pin_home_locked",
            "details_show",
            "details_hide",
            "download_video",
            "download_delete",
            "home_delete_both",
            "download_lock",
            "download_unlock",
            "play_audio_only",
            "play_with_video",
            "queue_playing_after_this",
            "queue_put_in_order_from_here",
            "go_to_channel",
            "go_to_podcast",
            "go_to_artist",
            "go_to_album",
            "group_add_channel",
            "group_add_show",
            "mark_played",
            "mark_unplayed",
            "item_action_play_next",
            "item_action_add_to_queue",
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
            "groups_rename",
            "group_delete",
            "playlist_rename",
            "playlist_delete",
        )

        val PLAIN_ACCESSIBILITY_STRINGS = listOf(
            "queue_remove_description",
            "pin_pin_description",
            "pin_unpin_description",
            "sort_and_filter_description",
            "explore_toggle_description",
            "ask_action_description",
            "queue_menu",
            "queue_group_menu",
            "queue_group_shuffle_play",
            "queue_reorder",
            "queue_group_reorder",
            "downloads_cancel",
            "download",
            "queue_row_in_group_spoken",
            "queue_in_order_choose_action",
            "queue_in_order_choose_number_spoken",
            "placement_now_spoken",
            "placement_after_spoken",
            "placement_end_spoken",
        )
    }
}
