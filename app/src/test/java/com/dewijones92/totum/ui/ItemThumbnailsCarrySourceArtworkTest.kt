package com.dewijones92.totum.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ItemThumbnailsCarrySourceArtworkTest {

    private val uiSources = File("src/main/java/com/dewijones92/totum/ui").walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .toList()

    private val bareItemThumbnail = Regex("""(?i)\w*url\s*=\s*[\w.()]*\bitem\.thumbnailUrl\b""")

    private val noSourceArtworkExists = setOf("PhoneAlbums.kt")

    @Test
    fun aMediaItemsThumbnailIsAlwaysReadThroughTheSourceArtwork() {
        val offenders = uiSources
            .filter { it.name !in noSourceArtworkExists }
            .filter { bareItemThumbnail.containsMatchIn(it.readText()) }
            .map { it.name }

        assertEquals(
            "these read a MediaItem's thumbnailUrl bare, so a row can lack the artwork every other surface " +
                "shows; use item.withArtworkFrom(LocalSourceArtwork.current).thumbnailUrl",
            emptyList<String>(),
            offenders,
        )
    }

    @Test
    fun theSurfacesThatShowAnItemsThumbnailAllUseTheSourceArtwork() {
        val users = uiSources.filter { "withArtworkFrom(LocalSourceArtwork.current)" in it.readText() }.map { it.name }

        assertTrue(users.toString(), users.containsAll(listOf("MediaItemRow.kt", "UpNext.kt")))
    }

    @Test
    fun theCardsDrawTheirItemsWithTheRowsOwnArtwork() {
        val sharers = uiSources.filter { "ArtworkWithProgress(" in it.readText() }.map { it.name }

        assertTrue(sharers.toString(), sharers.containsAll(listOf("MediaItemRow.kt", "CarryOn.kt", "PinnedRow.kt")))
    }
}
