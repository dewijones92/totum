package com.dewijones92.totum.ui.family

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.family.Adopted
import com.dewijones92.totum.data.family.FamilyId
import com.dewijones92.totum.data.family.FamilyOutcome
import com.dewijones92.totum.data.family.FromAfar
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.di.fake.FamilyOnATable
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.family.PrefsAdopted
import com.dewijones92.totum.family.words
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Two whole apps in one: the page that says yes on a device, and the page that asks on the phone. */
class APhoneComesToControlADeviceTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val table = FamilyOnATable()
    private val phone = FakeAppContainer().apply { familyRelay = table }
    private val tablet = FakeAppContainer().apply {
        familyRelay = table
        familyId = FamilyId("own-tablet", "Example Tablet")
        appPreferences.setHomeServer("home.example", "")
        appPreferences.setHomeServerToken("t-1")
    }

    private fun waitFor(tag: String) =
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun theNumberOnTheDeviceMakesThePhoneItsControllerUntilTheDeviceEndsIt() {
        var onThePhone by mutableStateOf(false)
        rule.runOnUiThread { tablet.family.here.start(flowOf(true), tablet.playbackQueue.state) }
        rule.setContent {
            TotumTheme {
                ControlledHereScreen(tablet, onBack = {}, modifier = Modifier.safeDrawingPadding())
                if (onThePhone) ControlFromHere(phone, tablet.familyId, signIn = "s2", title = "Example Tablet")
            }
        }
        rule.onNodeWithTag(LET_ASK_TAG).performScrollTo().performClick()
        waitFor(WAITING_TAG)
        TestShots.take("family-waiting")

        runBlocking { phone.family.pairing.askToControl("own-tablet") }
        waitFor(PIN_TAG)
        val shown = tablet.family.here.shown.value as TvPairingShown.Pin
        assertEquals("Example Phone", shown.phone)
        rule.onNodeWithTag(PIN_TAG).performScrollTo().assertIsDisplayed().assertTextContains(shown.pin)
        TestShots.take("family-number")

        rule.runOnIdle { onThePhone = true }
        rule.onNodeWithTag(START_CONTROLLING_TAG).performClick()
        rule.onNodeWithTag(ASK_TAG).performClick()
        waitFor(NUMBER_TAG)
        rule.onNodeWithTag(NUMBER_TAG).performTextInput(if (shown.pin == "000000") "000001" else "000000")
        rule.onNodeWithTag(ASK_TAG).performClick()
        waitFor(WHY_NOT_TAG)
        waitFor(NUMBER_TAG)
        rule.onNodeWithTag(NUMBER_TAG).performTextInput(shown.pin)
        rule.onNodeWithTag(ASK_TAG).performClick()
        waitFor(CONTROLLED_TAG)
        assertEquals("own-tablet", phone.family.devices.agreed.value.single().id)

        rule.runOnIdle { onThePhone = false }
        waitFor(CONTROLLER_TAG)
        rule.onNodeWithTag(CONTROLLER_TAG).assertIsDisplayed()
        assertFalse("no second phone can ask now", tablet.family.here.asking.value)
        rule.onNodeWithTag(LET_ASK_TAG).assertExists()
        TestShots.take("family-controlled")
        rule.onNodeWithTag(STOP_BEING_CONTROLLED_TAG).performClick()
        rule.waitUntil(WAIT_MS) { tablet.family.here.controller.value == null }
    }

    @Test
    fun aDoorShutFromElsewhereIsNotSaidToBeWaitingAndCanBeOpenedAgain() {
        rule.setContent {
            TotumTheme {
                ControlledHereScreen(tablet, onBack = {}, modifier = Modifier.safeDrawingPadding())
            }
        }
        rule.onNodeWithTag(LET_ASK_TAG).performScrollTo().performClick()
        waitFor(WAITING_TAG)

        rule.runOnIdle { tablet.family.here.letNobodyAsk() }
        waitFor(LET_ASK_TAG)
        rule.onNodeWithTag(WAITING_TAG).assertDoesNotExist()

        rule.onNodeWithTag(LET_ASK_TAG).performScrollTo().performClick()
        waitFor(WAITING_TAG)
    }

    @Test
    fun whoeverHoldsItIsToldHowManyCame() {
        val item = PlayableItem(
            MediaItem(MediaItemId("x"), SourceId("feed"), "Example Episode", publishedAt = null, duration = null),
            PlayHandle.Podcast(),
        ).toBackup()
        val sent = TargetQueueRequest(listOf(item, item, item), QueueMode.END)

        val said = FromAfar.Sent("Example Phone", sent, FamilyOutcome.DONE, items = 2).words(rule.activity.resources)

        assertEquals("➕ 2 items sent by Example Phone", said)
    }

    @Test
    fun whoHoldsTheDeviceSeesAllTheTimeWhoCanChangeWhatPlays() {
        val held = FakeAppContainer().apply {
            familyController = Adopted("phone", "Example Phone", "a secret")
            appPreferences.setHomeServer("home.example", "")
            appPreferences.setHomeServerToken("t-1")
        }
        rule.runOnUiThread { rule.activity.enableEdgeToEdge() }
        rule.setContent { TotumTheme { AppShell(held) } }
        waitFor(WHO_CONTROLS_TAG)
        rule.onNodeWithTag(WHO_CONTROLS_TAG).assertIsDisplayed().assertTextContains("Example Phone", substring = true)
        TestShots.take("family-standing-line-in-the-app")
    }

    @Test
    fun anAgreementOutlivesTheApp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "family-test"
        context.deleteSharedPreferences(file)
        val adopted = Adopted("own-tablet", "Example Tablet", "a secret", "s2", missingSinceMs = 5)
        PrefsAdopted(context, PrefsAdopted.DEVICES, file).keep(adopted)

        assertEquals(listOf(adopted), PrefsAdopted(context, PrefsAdopted.DEVICES, file).all())
        assertTrue(PrefsAdopted(context, PrefsAdopted.CONTROLLER, file).all().isEmpty())
        context.deleteSharedPreferences(file)
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
