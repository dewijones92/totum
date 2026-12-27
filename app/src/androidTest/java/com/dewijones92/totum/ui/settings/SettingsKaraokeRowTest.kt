package com.dewijones92.totum.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsKaraokeRowTest {

    @get:Rule
    val compose = createComposeRule()

    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @Test
    fun savingAnAddressTurnsKaraokeOnWithoutShowingTheAddress() {
        val container = FakeAppContainer()
        compose.setContent { TotumTheme { SettingsScreen(container, onBack = {}) } }

        compose.onNodeWithText(text(R.string.settings_karaoke)).performScrollTo()
        compose.onNodeWithText(text(R.string.settings_karaoke_off)).assertIsDisplayed()

        compose.onNodeWithText(text(R.string.settings_karaoke)).performClick()
        compose.onNodeWithTag(KARAOKE_ADDRESS_TAG).assertIsDisplayed().performTextInput(ADDRESS)
        compose.onAllNodesWithText(text(R.string.settings_karaoke_save)).onLast().performClick()
        compose.waitForIdle()

        assertTrue(container.karaoke.settings.value.isOn)
        assertEquals(ADDRESS, container.karaoke.settings.value.address)
        compose.onNodeWithText(text(R.string.settings_karaoke_on)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(text(R.string.settings_karaoke_off)).assertDoesNotExist()
        compose.onNodeWithText(HOST, substring = true).assertDoesNotExist()
        compose.onNodeWithText(HOST, substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText(PATH, substring = true, useUnmergedTree = true).assertDoesNotExist()
        TestShots.take("settings-hides-address")
    }

    @Test
    fun turningOffRemovesTheAddressAndShowsOff() {
        val container = FakeAppContainer()
        container.karaoke.setAddress(ADDRESS)
        compose.setContent { TotumTheme { SettingsScreen(container, onBack = {}) } }

        compose.onNodeWithText(text(R.string.settings_karaoke)).performScrollTo()
        compose.onNodeWithText(text(R.string.settings_karaoke_on)).assertIsDisplayed()
        compose.onNodeWithText(HOST, substring = true, useUnmergedTree = true).assertDoesNotExist()

        compose.onNodeWithText(text(R.string.settings_karaoke)).performClick()
        compose.onAllNodesWithText(text(R.string.settings_karaoke_remove)).onLast().performClick()
        compose.waitForIdle()

        assertFalse(container.karaoke.settings.value.isOn)
        assertEquals("", container.karaoke.settings.value.address)
        compose.onNodeWithText(text(R.string.settings_karaoke_off)).performScrollTo().assertIsDisplayed()
    }

    private companion object {
        const val HOST = "sing.example"
        const val PATH = "/list"
        const val ADDRESS = "https://$HOST$PATH"
    }
}
