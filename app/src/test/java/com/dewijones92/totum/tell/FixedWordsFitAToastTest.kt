package com.dewijones92.totum.tell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What is told where no page of Totum may be open is a toast, and Android cuts a toast after two lines. So the words of
 * our own must fit in it at the largest letters, and a name or a reason comes after them. On a tablet the build writes
 * "tablet" for "phone" (ADR 292), which is a letter longer, so both are measured.
 */
class FixedWordsFitAToastTest {
    private val texts: Map<String, List<String>> = File("src/main/res/values")
        .listFiles { file -> file.extension == "xml" }.orEmpty()
        .flatMap { RESOURCE.findAll(it.readText()) }
        .associate { found ->
            val (tag, name, inside) = found.destructured
            name to if (tag == "string") listOf(inside) else ITEM.findAll(inside).map { it.groupValues[1] }.toList()
        }

    private fun fixedPartOf(text: String): String = text
        .replace("\\u00A0", "\u00A0").replace("\\'", "'").replace("\\\"", "\"").replace("%%", "%")
        .replace(NUMBER, "1234")
        .substringBefore("%")

    private fun onATablet(text: String): String =
        PHONE.replace(text) { if (it.value == "Phone") "Tablet" else "tablet" }

    @Test
    fun `the fixed words of everything that may be a toast fit in one`() {
        val missing = TOLD_WITHOUT_A_PAGE - texts.keys
        assertEquals("no such text", emptyList<String>(), missing)

        val tooLong = TOLD_WITHOUT_A_PAGE
            .flatMap { name -> texts.getValue(name).map { name to it } }
            .flatMap { (name, text) -> setOf(text, onATablet(text)).map { name to fixedPartOf(it) } }
            .filter { (_, words) -> words.length > A_TOAST_SHOWS }

        assertEquals("over $A_TOAST_SHOWS characters", emptyList<Pair<String, String>>(), tooLong)
    }

    @Test
    fun `the measure counts a number as four digits and stops at a name`() {
        assertEquals("⚠️ Not installed: ", fixedPartOf("⚠️ Not installed: %1\$s"))
        assertEquals("↩️ 1234 back, 1234 kept", fixedPartOf("↩️ %1\$d back, %d kept"))
        assertEquals("📭 Not on this tablet", onATablet("📭 Not on this phone"))
        assertTrue(texts.size > MANY)
    }

    private companion object {
        val RESOURCE = Regex("""<(string|plurals) name="([^"]+)"[^>]*>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL)
        val ITEM = Regex("""<item [^>]*>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
        val PHONE = Regex("""\b[Pp]hone\b""")
        val NUMBER = Regex("""%(\d\$)?d""")
        const val MANY = 1_000

        val TOLD_WITHOUT_A_PAGE = listOf(
            // The tile, the shortcuts, what is shared to Totum.
            "settings_send_state_sent", "settings_send_state_no_sign_in", "settings_send_state_not_gathered",
            "settings_send_state_low_memory", "settings_send_state_refused", "settings_send_state_test_run",
            "treat_tile_set_up", "pin_gone", "share_no_link",
            "send_home_sending", "send_home_asked", "send_home_torrent", "send_home_refused",
            "send_home_waiting", "send_home_waiting_offline",
            // A report, from the note or after a crash.
            "report_status_sent", "report_toast_by_itself", "report_toast_no_network", "report_toast_part_sent",
            "report_toast_pi_no_reply", "report_toast_pi_error", "report_toast_by_hand", "report_toast_refused",
            "report_toast_not_saved", "report_status_nothing_waiting",
            // The buttons of a notification.
            "tidy_undone", "tidy_undone_both", "tidy_undone_only_kept", "tidy_undo_nothing",
            "item_action_next", "item_action_added", "item_action_downloading", "item_action_not_queued",
            "item_action_nothing_found", "item_action_moment_saved", "item_action_moment_held",
            // Pages that close as they say it, or lie over the lock screen.
            "quick_alarm_set_toast", "quick_alarm_refused", "dailyalarm_set_today_gone",
            "exsurge_restart_done", "exsurge_destination_missing", "exsurge_destination_behind_the_pin",
            "recorder_mic_refused", "recorder_camera_refused", "recorder_overlay_missing", "recorder_consent_refused",
            // A device goes away while the phone is in a pocket.
            "cast_went_away",
            // Another app comes to the front.
            "external_opening_iplayer", "external_opening_browser", "external_nothing_opens",
            "failures_more", "failures_more_plays",
            // Work that may end after its page was left.
            "devices_ended",
        )
    }
}
