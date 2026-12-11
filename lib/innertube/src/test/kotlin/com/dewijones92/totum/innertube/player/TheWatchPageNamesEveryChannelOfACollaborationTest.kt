package com.dewijones92.totum.innertube.player

import com.dewijones92.totum.common.isYouTubeChannelId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TheWatchPageNamesEveryChannelOfACollaborationTest {

    private fun resource(name: String): String =
        checkNotNull(javaClass.classLoader.getResource(name)) { "missing test resource $name" }.readText()

    @Test
    fun `a collaboration lists each channel with its own id`() {
        val credits = WatchNextParser.channelCredits(resource("next_collaboration_owner.json"))

        assertEquals(
            listOf(
                ChannelCredit("UCiCqm_Dz8v1NiSQK2ke9XMg", "Himanshu Gaur"),
                ChannelCredit("UCFSJSzWfh9b4PoPV38wMf8g", "Himanshu Gaur - Hindi"),
            ),
            credits,
        )
    }

    @Test
    fun `the subscription pop-ups inside the dialog are not channels`() {
        val credits = WatchNextParser.channelCredits(resource("next_collaboration_owner.json"))

        assertTrue(credits.none { it.name in setOf("Personalized", "None", "Unsubscribe") })
        assertEquals(credits.size, credits.map { it.channelId }.distinct().size)
    }

    @Test
    fun `a video with one owner lists that one channel`() {
        val credits = WatchNextParser.channelCredits(resource("next_single_owner.json"))

        assertEquals("Hugging Face", credits.single().name)
        assertTrue(credits.single().channelId.isYouTubeChannelId())
    }

    @Test
    fun `a page with no owner lists nothing rather than guessing`() {
        assertEquals(emptyList<ChannelCredit>(), WatchNextParser.channelCredits("""{"contents":{}}"""))
        assertEquals(emptyList<ChannelCredit>(), WatchNextParser.channelCredits("not json"))
    }
}
