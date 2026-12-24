package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.MediaItemId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFileNamesTest {

    @Test
    fun `a name is pinned to a digest of the id, so a file is still found by name after an update`() {
        assertEquals("81acaafba961bb831ec40eb965155e34.media", DownloadFileNames.current(MediaItemId("Aa")))
        assertEquals("fc686c314491e1f68bf1899fc54b2327.media", DownloadFileNames.current(MediaItemId("BB")))
        assertEquals(
            "2542283432f8b6b2e09d999a6adf7152.upgrade.media",
            DownloadFileNames.currentUpgrade(MediaItemId("ep-1"))
        )
        assertEquals(
            "2542283432f8b6b2e09d999a6adf7152.first-try.incoming.part",
            DownloadFileNames.currentIncoming(MediaItemId("ep-1"), upload = "first-try")
        )
    }

    @Test
    fun `two ids with one hash code have two names, and the old name is what it always was`() {
        assertEquals(DownloadFileNames.legacy(MediaItemId("Aa")), DownloadFileNames.legacy(MediaItemId("BB")))
        assertEquals("2112.media", DownloadFileNames.legacy(MediaItemId("Aa")))
        assertEquals("2112.upgrade.media", DownloadFileNames.legacyUpgrade(MediaItemId("BB")))
        assertNotEquals(DownloadFileNames.current(MediaItemId("Aa")), DownloadFileNames.current(MediaItemId("BB")))
    }

    @Test
    fun `a new name can never equal an old one, so the two kinds never meet`() {
        val ids = listOf("Aa", "BB", "ep-1", "jellyfin:abc", "https://example.com/feed?x=1&y=é")
            .map(::MediaItemId)
        ids.forEach { id ->
            assertTrue(DownloadFileNames.current(id).matches(Regex("[0-9a-f]{32}\\.media")))
            assertNotEquals(DownloadFileNames.legacy(id), DownloadFileNames.current(id))
        }
    }
}
