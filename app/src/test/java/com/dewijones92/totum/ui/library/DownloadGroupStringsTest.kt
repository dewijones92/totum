package com.dewijones92.totum.ui.library

import com.dewijones92.totum.domain.KindEmoji
import com.dewijones92.totum.domain.MediaContentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DownloadGroupStringsTest {

    private fun resource(name: String) = File("src/main/res/values/$name").readText()

    @Test
    fun `a download group card takes its emoji from the kind, none is written into its strings`() {
        val strings = resource("download_groups_strings.xml")
        val written = strings.lines().filter { KindEmoji.GROUP_FALLBACK in it }

        assertTrue("the group strings were found", "download_group_title" in strings)
        assertTrue("a group string names an emoji of its own:\n${written.joinToString("\n")}", written.isEmpty())
    }

    @Test
    fun `the item kind strings start with the same emoji the group cards use`() {
        val strings = resource("strings.xml")
        val wanted = mapOf(
            "item_kind_song" to KindEmoji.of(MediaContentKind.MUSIC),
            "item_kind_live" to KindEmoji.of(MediaContentKind.LIVE),
            "item_kind_was_live" to KindEmoji.of(MediaContentKind.WAS_LIVE),
            "item_kind_short" to KindEmoji.of(MediaContentKind.SHORT),
            "item_kind_audiobook" to KindEmoji.of(MediaContentKind.AUDIOBOOK),
            "item_kind_video" to KindEmoji.of(MediaContentKind.STANDARD, isVideo = true),
            "item_kind_episode" to KindEmoji.of(MediaContentKind.STANDARD, isVideo = false),
        )

        wanted.forEach { (name, emoji) ->
            val line = strings.lines().single { "name=\"$name\"" in it }
            assertEquals("$name starts with its kind's emoji", true, line.substringAfter('>').startsWith(emoji))
        }
    }
}
