package com.dewijones92.totum.kids

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.dewijones92.totum.ui.kids.KIDS_ALBUM_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_TO_THE_ALBUM_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORLD_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WhatCanBeTouchedHasANameTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun SemanticsNode.isNamed(): Boolean {
        val named = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        val written = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        return (named + written).any(String::isNotBlank)
    }

    private fun namelessAt(where: String): List<String> {
        val touched = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        assertTrue("nothing can be touched at $where", touched.isNotEmpty())
        return touched.filterNot { it.isNamed() }
            .map { "$where: ${it.config.getOrNull(SemanticsProperties.TestTag)} ${it.boundsInRoot}" }
    }

    @Test
    fun everyMapEveryPlaceAndTheAlbumTellTheNameOfWhatCanBeTouched() {
        val everything = Voyage(train = Stop.FIREWORKS, stickers = Stop.entries.toSet(), candles = 1)
        games.showTheVoyage(everything, widthDp = 1280, heightDp = 800)
        val nameless = mutableListOf<String>()
        Chapter.entries.reversed().forEach { chapter ->
            val name = chapter.name.lowercase()
            if (chapter != Chapter.FESTIVAL) games.touch("$KIDS_WORLD_TAG$name")
            nameless += namelessAt("the map of $name")
            chapter.stops.forEach { stop ->
                stops.open(stop)
                nameless += namelessAt(stop.name.lowercase())
                games.touch(KIDS_HOME_TAG)
            }
        }
        games.touch(KIDS_TO_THE_ALBUM_TAG)
        compose.onNodeWithTag(KIDS_ALBUM_TAG).assertIsDisplayed()
        nameless += namelessAt("the album")
        assertEquals(emptyList<String>(), nameless)
    }
}
