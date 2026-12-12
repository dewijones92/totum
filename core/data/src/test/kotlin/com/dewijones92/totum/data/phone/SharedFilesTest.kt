package com.dewijones92.totum.data.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedFilesTest {

    @Test
    fun `opening an audio file with Totum offers that file`() {
        val offers = SharedFiles.offers("android.intent.action.VIEW", "audio/mpeg", "content://x/1", emptyList())

        assertEquals(listOf(SharedFileOffer("content://x/1", "audio/mpeg")), offers)
    }

    @Test
    fun `opening a video file offers it, and a file address too`() {
        val offers = SharedFiles.offers("android.intent.action.VIEW", "video/mp4", "file:///sdcard/a.mp4", emptyList())

        assertEquals(listOf(SharedFileOffer("file:///sdcard/a.mp4", "video/mp4")), offers)
    }

    @Test
    fun `a web or app link is never a file`() {
        for (link in listOf("https://www.youtube.com/watch?v=abc", "http://x/y.mp3", "totum://auth?token=t")) {
            assertTrue(
                link,
                SharedFiles.offers("android.intent.action.VIEW", "audio/mpeg", link, emptyList()).isEmpty()
            )
        }
    }

    @Test
    fun `a viewed file of another kind is not offered`() {
        assertTrue(
            SharedFiles.offers("android.intent.action.VIEW", "image/png", "content://x/1", emptyList()).isEmpty()
        )
        assertTrue(
            SharedFiles.offers("android.intent.action.VIEW", "application/pdf", "content://x/1", emptyList()).isEmpty()
        )
    }

    @Test
    fun `a shared audio file offers its stream`() {
        val offers = SharedFiles.offers("android.intent.action.SEND", "audio/*", null, listOf("content://x/1"))

        assertEquals(listOf(SharedFileOffer("content://x/1", null)), offers)
    }

    @Test
    fun `sharing several files offers each, once`() {
        val offers = SharedFiles.offers(
            "android.intent.action.SEND_MULTIPLE",
            "video/*",
            null,
            listOf("content://x/1", "content://x/2", "content://x/1"),
        )

        assertEquals(listOf("content://x/1", "content://x/2"), offers.map { it.uri })
    }

    @Test
    fun `a single share ignores a second stream`() {
        val offers = SharedFiles.offers(
            "android.intent.action.SEND",
            "audio/mpeg",
            null,
            listOf("content://x/1", "content://x/2"),
        )

        assertEquals(listOf(SharedFileOffer("content://x/1", "audio/mpeg")), offers)
    }

    @Test
    fun `shared text, a link or a photo offers nothing`() {
        assertTrue(SharedFiles.offers("android.intent.action.SEND", "text/plain", null, emptyList()).isEmpty())
        assertTrue(
            SharedFiles.offers("android.intent.action.SEND", "image/jpeg", null, listOf("content://x/1")).isEmpty()
        )
        assertTrue(SharedFiles.offers("android.intent.action.SEND", "*/*", null, listOf("content://x/1")).isEmpty())
        assertTrue(SharedFiles.offers(null, null, null, emptyList()).isEmpty())
    }

    @Test
    fun `an address that is not a file or a content address is dropped`() {
        val offers = SharedFiles.offers(
            "android.intent.action.SEND_MULTIPLE",
            "audio/*",
            null,
            listOf("https://x/a.mp3", "content://x/2", ""),
        )

        assertEquals(listOf("content://x/2"), offers.map { it.uri })
    }

    @Test
    fun `a wildcard type is not passed on as the file's own type`() {
        val offers = SharedFiles.offers("android.intent.action.SEND_MULTIPLE", "audio/*", null, listOf("content://x/1"))

        assertEquals(null, offers.single().mimeType)
    }

    @Test
    fun `the log description names the action and counts but no address`() {
        val line = SharedFiles.describe(
            "android.intent.action.SEND_MULTIPLE",
            "audio/*",
            null,
            listOf("content://secret/1"),
            1
        )

        assertTrue(line, "action=SEND_MULTIPLE" in line)
        assertTrue(line, "type=audio/*" in line)
        assertTrue(line, "streams=1" in line)
        assertTrue(line, "offered=1" in line)
        assertTrue(line, "secret" !in line)
    }
}
