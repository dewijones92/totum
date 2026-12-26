package com.dewijones92.totum.ui.search

import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.tell.MessageButton
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.MESSAGE_TAG
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The bar used to lie behind the keyboard, so an Undo offered while a search was being typed could not be seen. */
class AMessageStaysAboveTheKeyboardTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private lateinit var container: FakeAppContainer
    private lateinit var keyboardSetting: String

    @Before
    fun keyboardOnTheScreen() {
        keyboardSetting = PhoneInHand.shell("settings get secure $SETTING").trim()
        PhoneInHand.shell("settings put secure $SETTING 1")
    }

    @After
    fun tearDown() {
        SearchRequests.consumed()
        compose.runOnUiThread { if (::container.isInitialized) container.applicationScope.cancel() }
        PhoneInHand.shell("settings put secure $SETTING ${keyboardSetting.takeIf { it == "1" } ?: "0"}")
    }

    private fun topOfTheKeyboard(): Int? {
        val window = compose.activity.window.decorView
        val insets = ViewCompat.getRootWindowInsets(window) ?: return null
        if (!insets.isVisible(WindowInsetsCompat.Type.ime())) return null
        return window.height - insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
    }

    @Test
    fun anUndoOfferedWhileYouTypeIsAboveTheKeyboardAndCanBeTapped() {
        val engine = FakeYtDlpEngine().apply {
            registerSearch("time", listOf(FakeYtDlpEngine.sampleSearchEntry(id = "film", title = FILM)))
        }
        compose.runOnUiThread {
            container = FakeAppContainer(ytDlpEngine = engine)
            compose.activity.setContent { TotumTheme { AppShell(container, askForNotifications = {}) } }
        }
        compose.waitForIdle()
        compose.runOnUiThread { SearchRequests.request("time", via = "test") }
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodes(hasText(FILM, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasSetTextAction()).onFirst().performClick()
        compose.waitUntil(WAIT_MS) { topOfTheKeyboard() != null }

        var undone = 0
        val undo = MessageButton("Undo", STAYS_MS) { undone++ }
        container.teller.tell(Message.Plain("Removed from the queue", "test", undo))

        compose.waitUntil(WAIT_MS) {
            val bar = compose.onAllNodes(hasText("Removed from the queue")).fetchSemanticsNodes().firstOrNull()
            val keyboard = topOfTheKeyboard()
            bar != null && keyboard != null && bar.boundsInWindow.bottom <= keyboard
        }
        compose.onNodeWithTag(MESSAGE_TAG).assertExists()
        TestShots.take("message-above-the-keyboard", withoutToasts = true)
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(WAIT_MS) { undone > 0 }
        assertEquals(1, undone)
    }

    private companion object {
        const val SETTING = "show_ime_with_hard_keyboard"
        const val FILM = "A film about time"
        const val WAIT_MS = 15_000L
        const val STAYS_MS = 60_000L
    }
}
