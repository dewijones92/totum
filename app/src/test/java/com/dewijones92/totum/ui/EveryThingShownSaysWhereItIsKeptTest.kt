package com.dewijones92.totum.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EveryThingShownSaysWhereItIsKeptTest {

    private val drawsAThing = Regex(
        """(?<!fun )\b(MediaThumbnail|ArtworkWithProgress|CollectionRow|SourceArtwork|AsyncImage)\(""" +
            """|\bitem\.rowFace\(\)""",
    )

    private val saysWhere = Regex(
        """\b(KeptLines|HoldingLines|OnThePiLine|PinFacts|ItemCardFacts|MediaItemStatus|MediaItemRow|OfflineLine)\(""",
    )

    private val agreedToSayNothing = mapOf(
        "MediaThumbnail.kt" to "the picture itself",
        "SourceAvatar.kt" to "a channel or a show, not a thing to play",
        "AllSubscriptionsScreen.kt" to "a channel or a show, not a thing to play",
        "CommentCard.kt" to "the picture of whoever wrote it, not a thing to play",
        "SourceHeader.kt" to "a page's header: every row under it says its own",
        "FullPlayer.kt" to "About this, on the same page, says it",
        "MiniPlayerBar.kt" to "says what is playing from where instead",
        "PhotoGrid.kt" to "every photo in it is on the phone, as its title says",
        "PhotoViewer.kt" to "opened from the grid of the phone's photos",
        "PhoneAlbums.kt" to "gives its row the count to say",
        "RefineOrderPage.kt" to "its rows are small to show many at once, and the queue under it says it for each",
    )

    private val silent = File("src/main/java/com/dewijones92/totum/ui").walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .filter { file -> file.readText().let { drawsAThing.containsMatchIn(it) && !saysWhere.containsMatchIn(it) } }
        .map { it.name }
        .toSortedSet()

    @Test
    fun `every screen that draws something to play says where it is kept, or is an agreed exception`() {
        assertEquals(
            "a screen here draws a thing without saying where it is kept: use KeptLines or HoldingLines, or agree " +
                "an exception and record it in ADR 108",
            agreedToSayNothing.keys.toSortedSet(),
            silent,
        )
    }

    @Test
    fun `a text says where a copy is in the words of ADR 292, not in the ones it had before`() {
        val old = Regex(
            "ready offline|saved offline|only be streamed|On 🏠 Pi|this 📱 Phone|📥 [Oo]n the phone|to 📱 Phone</",
        )
        val texts = File("src/main/res/values").walkTopDown().filter { it.extension == "xml" }.toList()
        assertTrue("the texts were not found", texts.isNotEmpty())
        val back = texts.flatMap { file -> file.readLines().filter(old::containsMatchIn).map { "${file.name}: $it" } }

        assertEquals("say it as KeptLines does: On this phone, Also on the Pi, Online only", emptyList<String>(), back)
    }
}
