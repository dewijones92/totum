package com.dewijones92.totum.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.parts.nameOf
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.FILTER_FIELD_TAG
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ASettingsSearchPickLandsOnItsRowTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val focus = SettingsFocus()

    @Test
    fun aPickScrollsToARowFarDownThePageAndTintsItForAMoment() {
        composeTestRule.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalSettingsFocus provides focus) {
                    Column(Modifier.size(320.dp, 400.dp).verticalScroll(rememberScrollState())) {
                        SettingsSearchBox(focus, open = {}) {
                            Column {
                                Spacer(Modifier.height(FAR.dp))
                                AnchoredRow(SettingsRow.DRIVE_BACKUP) { Text(THE_ROW) }
                                Spacer(Modifier.height(FAR.dp))
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.onNodeWithText(THE_ROW).assertIsNotDisplayed()

        composeTestRule.onNodeWithTag(FILTER_FIELD_TAG).performTextInput("google drive")
        val result = hasTestTag(SETTINGS_RESULT_TAG) and hasText(context.getString(SettingsRow.DRIVE_BACKUP.label))
        composeTestRule.onNode(result).performScrollTo().performClick()

        composeTestRule.onNodeWithText(THE_ROW).assertIsDisplayed()
        assertEquals(SettingsRow.DRIVE_BACKUP, focus.highlighted)

        composeTestRule.mainClock.advanceTimeBy(LONGER_THAN_THE_TINT_MS)
        composeTestRule.waitForIdle()
        assertEquals(null, focus.highlighted)
    }

    @Test
    fun aPartOfTotumIsFoundByItsNameAndOpens() {
        val opened = mutableListOf<TotumPart>()
        composeTestRule.setContent {
            TotumTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SettingsSearchBox(focus, open = {}, parts = partsWithoutARow, onPart = { opened += it }) {}
                }
            }
        }
        partsWithoutARow.forEach { part ->
            val name = context.getString(part.title)
            composeTestRule.onNodeWithTag(FILTER_FIELD_TAG).performTextInput(context.resources.nameOf(part))
            val result = hasTestTag(SETTINGS_RESULT_TAG) and hasText(name) and hasText(context.getString(part.line))
            composeTestRule.onNode(result).performScrollTo().performClick()
        }
        assertEquals(partsWithoutARow, opened)
    }

    private companion object {
        const val FAR = 2_000
        const val THE_ROW = "the row itself"
        const val LONGER_THAN_THE_TINT_MS = 3_000L
    }
}
