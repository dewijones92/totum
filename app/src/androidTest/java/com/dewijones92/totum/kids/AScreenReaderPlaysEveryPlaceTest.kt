package com.dewijones92.totum.kids

import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.dewijones92.totum.support.StandInScreenReader
import com.dewijones92.totum.ui.kids.KIDS_SCENE_TAG
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AScreenReaderPlaysEveryPlaceTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun doubleTap(tag: String) {
        val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
        compose.runOnUiThread {
            val told = checkNotNull(games.view).accessibilityNodeProvider
            val seen = checkNotNull(told.createAccessibilityNodeInfo(node.id)) { "$tag is hidden from a screen reader" }
            assertTrue("$tag is not said to be on the screen", seen.isVisibleToUser)
            assertFalse("$tag has no name", seen.contentDescription.isNullOrBlank() && seen.text.isNullOrBlank())
            assertTrue(
                "$tag cannot be pressed",
                told.performAction(node.id, AccessibilityNodeInfo.ACTION_CLICK, null),
            )
        }
        compose.waitForIdle()
    }

    @Test
    fun everyPlaceIsPlayedToItsEndWithDoubleTapsAlone() = StandInScreenReader.whileOn {
        games.showTheVoyage(stops.at(Stop.PATCH))
        games.pressedInstead = ::doubleTap
        Stop.entries.forEach { stop ->
            stops.open(stop)
            stops.play(stop)
            if (stop.endsItsChapter) games.touch(KIDS_SCENE_TAG)
            assertTrue("$stop cannot be finished", stop in games.voyage.stickers)
        }
    }
}
