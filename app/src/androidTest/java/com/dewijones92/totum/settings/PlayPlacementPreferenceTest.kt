package com.dewijones92.totum.settings

import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.radio.RadioVariety
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class PlayPlacementPreferenceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    @After
    fun leaveNothingBehind() {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun preferences() = SharedPrefsAppPreferences(context, PREFS)

    @Test
    fun aFreshStoreRemembersNow() {
        assertEquals(PlayPlacement.NOW, preferences().settings.value.playPlacement)
    }

    @Test
    fun everyPlacementSurvivesBeingReadBackByANewInstance() {
        PlayPlacement.entries.forEach { placement ->
            preferences().setPlayPlacement(placement)

            assertEquals(placement, preferences().settings.value.playPlacement)
        }
    }

    @Test
    fun howVariedARadioIsStartsBalancedAndSurvivesBeingReadBack() {
        assertEquals(RadioVariety.BALANCED, preferences().settings.value.radioVariety)
        RadioVariety.entries.forEach { variety ->
            preferences().setRadioVariety(variety)

            assertEquals(variety, preferences().settings.value.radioVariety)
        }
    }

    @Test
    fun aStoredNameThatIsNoLongerAPlacementFallsBackToNow() {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .edit().putString("play_placement", "RETIRED").commit()

        assertEquals(PlayPlacement.NOW, preferences().settings.value.playPlacement)
    }

    @Test
    fun aFreshStoreLeavesTheShortsTickUnticked() {
        assertEquals(false, preferences().settings.value.shuffleIncludeShorts)
    }

    @Test
    fun theShortsTickSurvivesBeingReadBackByANewInstanceTickedOrUnticked() {
        preferences().setShuffleIncludeShorts(true)
        assertEquals(true, preferences().settings.value.shuffleIncludeShorts)

        preferences().setShuffleIncludeShorts(false)
        assertEquals(false, preferences().settings.value.shuffleIncludeShorts)
    }

    @Test
    fun aFreshStoreLeavesTheRandomStartsTickUnticked() {
        assertEquals(false, preferences().settings.value.shuffleRandomStarts)
    }

    @Test
    fun theRandomStartsTickSurvivesBeingReadBackByANewInstanceTickedOrUnticked() {
        preferences().setShuffleRandomStarts(true)
        assertEquals(true, preferences().settings.value.shuffleRandomStarts)

        preferences().setShuffleRandomStarts(false)
        assertEquals(false, preferences().settings.value.shuffleRandomStarts)
    }

    private companion object {
        const val PREFS = "play_placement_test_settings"
    }
}
