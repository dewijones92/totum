package com.dewijones92.totum.recorder

import android.content.Context
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TheRecorderKeepsWhatWasSwitchedOffTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = RecorderChoiceStore(context)
    private lateinit var before: RecorderChoices

    @Before
    fun everythingIsOn() {
        before = store.read()
        store.write(RecorderChoices())
    }

    @After
    fun putTheChoicesBack() = store.write(before)

    @Test
    fun aVoiceSwitchedOffIsStillOffWhenAndroidRebuildsTheDialog() {
        val intent = RecorderActivity.intent(context, from = "test")
        ActivityScenario.launch<RecorderActivity>(intent).use { screen ->
            compose.onAllNodes(isToggleable())[VOICE].performScrollTo().assertIsOn().performClick()
            compose.onAllNodes(isToggleable())[VOICE].assertIsOff()

            screen.recreate()

            compose.onAllNodes(isToggleable())[VOICE].performScrollTo().assertIsOff()
            compose.onAllNodes(isToggleable())[FACE].performScrollTo().assertIsOn()
        }
    }

    private companion object {
        const val VOICE = 0
        const val FACE = 1
    }
}
