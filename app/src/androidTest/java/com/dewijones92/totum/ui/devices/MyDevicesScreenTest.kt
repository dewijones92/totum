package com.dewijones92.totum.ui.devices

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.dewijones92.totum.R
import com.dewijones92.totum.data.home.DeviceFacts
import com.dewijones92.totum.data.home.DeviceTold
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.support.KeyboardOnTheScreen
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.account.AccountScreen
import com.dewijones92.totum.ui.account.AccountSubPage
import com.dewijones92.totum.ui.common.MESSAGE_TAG
import com.dewijones92.totum.ui.common.MessagesHere
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MyDevicesScreenTest {

    @get:Rule(order = KeyboardOnTheScreen.BEFORE_THE_PAGE)
    val keyboard = KeyboardOnTheScreen()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val container = FakeAppContainer()
    private val devices get() = container.signedInDevices

    private fun text(@StringRes id: Int, vararg with: Any) = rule.activity.getString(id, *with)

    private fun onTheAccountPage() {
        rule.setContent {
            var open by remember { mutableStateOf<AccountSubPage?>(null) }
            TotumTheme {
                MessagesHere(container.teller) { AccountScreen(container, open, onOpen = { open = it }, onBack = {}) }
            }
        }
        rule.onNodeWithText(text(R.string.devices_title)).performClick()
    }

    private fun signedIn() {
        val now = System.currentTimeMillis()
        container.appPreferences.setHomeServer("home.example", "")
        container.appPreferences.setHomeServerToken("t-1")
        devices.devices = listOf(
            SignedInDevice("a1", "Example Phone (a3f9)", now - 40 * DAY_MS, now, isThisOne = true),
            SignedInDevice("b2", "Kitchen tablet (77c1)", now - 20 * DAY_MS, now - 2 * DAY_MS - 1),
            SignedInDevice("c3", "Acme Tab 5", now - 9 * DAY_MS, now - 5 * DAY_MS - 1),
            SignedInDevice("tv1", "Living room", isTv = true),
        )
    }

    /** What a tablet that was in use a moment ago told, with a Totum older than this one's. */
    private fun theTabletHasTold() {
        val facts = DeviceFacts(
            kind = DeviceFacts.TABLET,
            model = "Acme Tab 5",
            android = "15",
            totum = "0.1.7",
            battery = 82,
            charging = true,
            freeBytes = 12_000_000_000,
            network = DeviceFacts.WIFI,
            homeAddress = "192.0.2.7",
            timeZone = "Europe/London",
            country = "GB",
            waiting = 3,
            playsOn = "Living room TV",
        )
        container.deviceFacts = DeviceFacts(DeviceFacts.PHONE, "Example Phone", totum = "0.1.9", waiting = 0)
        runBlocking { container.deviceBook.tell(DeviceTold("b2", "own-b", facts)) }
    }

    private fun waitFor(words: String) =
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText(words, substring = true).fetchSemanticsNodes().isNotEmpty() }

    /** And waits for the keyboard, which moves what is to be tapped next away from under the tap. */
    private fun write(tag: String, words: String) {
        rule.onNodeWithTag(tag).performScrollTo().performTextInput(words)
        keyboard.waitUntilUp(rule)
    }

    private fun waitUntilGone(words: String) =
        rule.waitUntil(WAIT_MS) { rule.onAllNodesWithText(words).fetchSemanticsNodes().isEmpty() }

    @Test
    fun aDeviceIsSignedOutFromTheAccountPageAndThenAllTheOthers() {
        signedIn()
        onTheAccountPage()
        waitFor("Kitchen tablet (77c1)")
        rule.onNodeWithText(text(R.string.devices_this_one)).assertIsDisplayed()
        rule.onNodeWithText("⚪ " + text(R.string.devices_last_used, "2 days ago")).assertExists()
        rule.onNodeWithText(text(R.string.devices_tv, "Living room")).assertExists()
        val name = rule.onNodeWithText("Example Phone (a3f9)", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val button = rule.onNodeWithText(text(R.string.devices_change_name)).getUnclippedBoundsInRoot()
        assertTrue("no button takes room from a name", name.bottom <= button.top)
        TestShots.take("my-devices")

        rule.onNodeWithTag(signOutTag("b2")).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.devices_confirm_title, "Kitchen tablet (77c1)")).assertIsDisplayed()
        TestShots.take("my-devices-confirm")
        rule.onNodeWithTag(CONFIRM_TAG).performClick()
        waitUntilGone("Kitchen tablet (77c1)")
        assertEquals(listOf("b2"), devices.asked)

        devices.refusing["c3"] = HomeAnswer.No("❌ why not", 500)
        rule.onNodeWithTag(SIGN_OUT_ALL_TAG).performScrollTo().performClick()
        rule.onNodeWithTag(CONFIRM_TAG).performClick()
        waitFor(text(R.string.devices_stayed, "❌ why not"))
        waitUntilGone(text(R.string.devices_tv, "Living room"))
        assertEquals(listOf("b2", "c3", "tv1"), devices.asked)

        rule.onNodeWithTag(GOOGLES_PAGE_TAG).performScrollTo().assertIsDisplayed()
        TestShots.take("my-devices-youtube")
        rule.onNodeWithText("Example Phone (a3f9)").assertExists()
    }

    @Test
    fun withNoHomeServerThePageSaysSoAndStillTellsAboutYouTube() {
        container.appPreferences.setHomeServer("", "")
        onTheAccountPage()

        waitFor(text(R.string.devices_none_set_up))
        rule.onNodeWithTag(GOOGLES_PAGE_TAG).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aServerThatDoesNotAnswerIsAskedAgainByAButton() {
        signedIn()
        devices.instead = HomeAnswer.No("❌ no answer", unreachable = true)
        onTheAccountPage()
        waitFor(text(R.string.devices_no_answer))
        TestShots.take("my-devices-no-answer")

        devices.instead = null
        rule.onNodeWithText(text(R.string.devices_try_again)).performClick()

        waitFor("Kitchen tablet (77c1)")
    }

    @Test
    fun theNameOfThisDeviceIsTheOneItSignsInWith() {
        signedIn()
        onTheAccountPage()
        waitFor(text(R.string.devices_change_name))
        rule.onNodeWithText(text(R.string.devices_change_name)).performScrollTo().performClick()

        rule.onNodeWithTag(NAME_TAG).assertTextContains("Example Phone")
        rule.onNodeWithText(text(R.string.devices_rename_why)).assertIsDisplayed()
        TestShots.take("my-devices-name")
    }

    @Test
    fun aDevicesOwnPageTellsEverythingAndKeepsALabelAndANote() {
        signedIn()
        theTabletHasTold()
        onTheAccountPage()
        waitFor(text(R.string.devices_totum_old_short, "0.1.7"))
        TestShots.take("my-devices-facts")

        rule.onNodeWithTag(deviceTag("b2")).performScrollTo().performClick()
        listOf(
            text(R.string.devices_model, "Acme Tab 5"),
            text(R.string.devices_totum_old, "0.1.7", "0.1.9"),
            text(R.string.devices_battery_charging, 82),
            text(R.string.devices_home_address, "192.0.2.7"),
            text(R.string.devices_plays_on, "Living room TV"),
            rule.activity.resources.getQuantityString(R.plurals.devices_waiting, 3, 3),
            text(R.string.devices_internet_address),
        ).forEach { rule.onNodeWithText(it).assertExists() }
        TestShots.take("my-device-page")

        write(LABEL_TAG, "Playroom")
        rule.onNodeWithText("🧒").performScrollTo().performClick()
        rule.onNodeWithText("🧒").assertIsSelected()
        write(NOTE_TAG, "Lives on the shelf")
        rule.onNodeWithTag(SAVE_TAG).performScrollTo().performClick()
        waitFor(text(R.string.devices_marked))
        rule.onNodeWithTag(MESSAGE_TAG).assertIsDisplayed()
        rule.onNodeWithTag(NOTE_TAG).assertIsNotFocused()
        TestShots.take("my-device-marked")
        rule.onNodeWithText(text(R.string.devices_sent_name, "Kitchen tablet (77c1)")).assertExists()

        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("🧒 Playroom")
        rule.onNodeWithText(text(R.string.devices_note_shown, "Lives on the shelf")).assertExists()
        TestShots.take("my-devices-marked")
    }

    @Test
    fun aSignOutThatFailsIsToldBesideItsButtonAlsoAfterASave() {
        signedIn()
        devices.refusing["b2"] = HomeAnswer.No("❌ why not", 500)
        onTheAccountPage()
        waitFor("Kitchen tablet (77c1)")
        rule.onNodeWithTag(deviceTag("b2")).performScrollTo().performClick()
        write(LABEL_TAG, "Playroom")
        rule.onNodeWithTag(SAVE_TAG).performScrollTo().performClick()
        waitFor(text(R.string.devices_marked))
        waitUntilGone(text(R.string.devices_marked))

        val answers = CompletableDeferred<Unit>()
        devices.beforeAnswering = { answers.await() }
        rule.onNodeWithTag(PAGE_ACTION_TAG).performScrollTo().performClick()
        rule.onNodeWithTag(CONFIRM_TAG).performClick()
        waitFor(text(R.string.devices_signing_out))
        rule.onNodeWithTag(PAGE_ACTION_TAG).assertIsNotEnabled()
        answers.complete(Unit)
        waitFor(text(R.string.devices_stayed, "❌ why not"))
        rule.onNodeWithTag(STAYED_TAG).assertIsDisplayed()
        TestShots.take("my-device-stayed")
    }

    @Test
    fun aHomeServerFromBeforeTheFactsStillShowsTheList() {
        signedIn()
        container.deviceBook.instead = HomeAnswer.No("❌ old", 404, piTooOld = true)
        onTheAccountPage()

        waitFor(text(R.string.devices_facts_too_old))
        rule.onNodeWithText("Kitchen tablet (77c1)").assertExists()
        rule.onNodeWithTag(deviceTag("b2")).performScrollTo().performClick()
        waitFor(text(R.string.devices_signed_in_since, "").trim())
        rule.onNodeWithTag(LABEL_TAG).performScrollTo().assertIsDisplayed()

        rule.onNodeWithTag(PAGE_ACTION_TAG).performScrollTo().performClick()
        rule.onNodeWithTag(CONFIRM_TAG).performClick()
        waitFor(text(R.string.devices_others))
        assertEquals(listOf("b2"), devices.asked)
    }

    private companion object {
        const val DAY_MS = 86_400_000L
        const val WAIT_MS = 10_000L
    }
}
