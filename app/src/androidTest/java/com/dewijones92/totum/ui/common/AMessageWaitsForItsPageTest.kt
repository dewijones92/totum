package com.dewijones92.totum.ui.common

import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.test.core.app.ActivityScenario
import com.dewijones92.totum.support.StandInScreenReader
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.tell.MessageBoard
import com.dewijones92.totum.tell.MessageButton
import com.dewijones92.totum.tell.Teller
import com.dewijones92.totum.theme.TotumTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** On the real clock and with the real windows of Android, whose focus decides where a message is shown. */
@OptIn(ExperimentalMaterial3Api::class)
class AMessageWaitsForItsPageTest {
    private val scope = CoroutineScope(Dispatchers.Main)
    private val toasted = CopyOnWriteArrayList<String>()
    private val teller = Teller(scope, toast = { toasted += it })
    private var menu by mutableStateOf(false)
    private var sheet by mutableStateOf(false)

    @After
    fun tearDown() = scope.cancel()

    private fun onAPage(what: (ActivityScenario<ComponentActivity>) -> Unit) =
        ActivityScenario.launch(ComponentActivity::class.java).use { page ->
            page.onActivity { it.setContent { TotumTheme { Page() } } }
            page.waitForFocus(true)
            what(page)
        }

    @Composable
    private fun Page() = MessagesHere(teller, Modifier.fillMaxSize()) {
        Box {
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem({ Text("Pick") }, onClick = {})
            }
        }
        if (sheet) ModalBottomSheet(onDismissRequest = { sheet = false }) { Text("A sheet") }
    }

    private fun ActivityScenario<ComponentActivity>.waitForFocus(wanted: Boolean) =
        waitUntil("the page to have the focus=$wanted") {
            var has = !wanted
            onActivity { has = it.hasWindowFocus() }
            has == wanted
        }

    private fun waitUntil(what: String, there: () -> Boolean) {
        val giveUpAt = SystemClock.uptimeMillis() + WAIT_MS
        while (!there()) {
            check(SystemClock.uptimeMillis() < giveUpAt) { "waited ${WAIT_MS}ms for $what" }
            Thread.sleep(LOOK_AGAIN_MS)
        }
    }

    /** Past the moment from which what is on the bar counts as seen, with the page in front all the while. */
    private fun ActivityScenario<ComponentActivity>.showsItUntilItIsSeen() {
        Thread.sleep(MessageBoard.SEEN_AFTER_MS + A_LITTLE_MORE_MS)
        onActivity { assertTrue("the page still has the focus", it.hasWindowFocus()) }
    }

    private fun onTheBar() = teller.showing.value?.message?.words

    @Test
    fun whatIsPickedInAMenuIsToldOnThePageOnceTheMenuIsGone() = onAPage { page ->
        page.onActivity { menu = true }
        page.waitForFocus(false)

        page.onActivity {
            teller.wentWell("Added", "test")
            menu = false
        }

        waitUntil("the message on the bar") { onTheBar() == "Added" }
        assertTrue("and not also as a toast: $toasted", toasted.isEmpty())
    }

    @Test
    fun aLongFailureUnderASheetIsAToastAndIsOnTheBarOnceTheSheetIsClosed() = onAPage { page ->
        page.onActivity { sheet = true }
        page.waitForFocus(false)

        page.onActivity { teller.failed(LONG, "test") }
        waitUntil("the toast") { toasted.isNotEmpty() }
        assertEquals(listOf(LONG), toasted.toList())
        assertNull("nobody could see it under the sheet", onTheBar())

        page.onActivity { sheet = false }
        waitUntil("the message on the bar") { onTheBar() == LONG }
    }

    @Test
    fun anUndoThatASheetCoversIsOfferedAgainOnceTheSheetIsClosed() = onAPage { page ->
        val undo = Message.Plain("Removed", "test", MessageButton("Undo", atLeastMs = WAIT_MS) {})
        page.onActivity { teller.tell(undo) }
        waitUntil("the Undo on the bar") { onTheBar() == "Removed" }

        page.onActivity { sheet = true }
        page.waitForFocus(false)
        waitUntil("the Undo to wait for its page") { onTheBar() == null }

        page.onActivity { sheet = false }
        waitUntil("the Undo again on the bar") { onTheBar() == "Removed" }
    }

    /** What was not seen yet is told as a toast when it is covered, so no toast says that the Undo counted as seen. */
    @Test
    fun anUndoThatWasSeenComesBackOnceAfterASheetCoversIt() = onAPage { page ->
        val undo = Message.Plain("Removed", "test", MessageButton("Undo", atLeastMs = A_LONG_OFFER_MS) {})
        page.onActivity { teller.tell(undo) }
        waitUntil("the Undo on the bar") { onTheBar() == "Removed" }
        page.showsItUntilItIsSeen()

        page.onActivity { sheet = true }
        waitUntil("the Undo to wait for its page") { onTheBar() == null }
        page.onActivity { sheet = false }
        waitUntil("the Undo again on the bar") { onTheBar() == "Removed" }
        val again = teller.showing.value
        page.showsItUntilItIsSeen()

        page.onActivity { sheet = true }
        page.waitForFocus(false)
        page.onActivity { teller.failed("Did not work", "test") }
        waitUntil("the failure as a toast, by when the bar has been covered for long enough") { toasted.isNotEmpty() }
        assertEquals("the Undo was never a toast", listOf("Did not work"), toasted.toList())
        assertEquals("the second time it is not begun again, its time runs on", again, teller.showing.value)
    }

    @Test
    fun aScreenReaderIsGivenTheWordsByItself() = StandInScreenReader.whileOn { automation ->
        onAPage {
            automation.executeAndWaitForEvent(
                { teller.failed(LONG, "test") },
                { event ->
                    event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                        event.contentChangeTypes and AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_APPEARED != 0 &&
                        event.text.any { LONG in it }
                },
                WAIT_MS,
            )
        }
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val LOOK_AGAIN_MS = 20L
        const val A_LITTLE_MORE_MS = 200L
        const val A_LONG_OFFER_MS = 120_000L
        const val LONG = "❌ Couldn't save it: there is no room left on this phone"
    }
}
