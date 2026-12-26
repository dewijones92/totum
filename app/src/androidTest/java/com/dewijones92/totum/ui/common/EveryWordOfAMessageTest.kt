package com.dewijones92.totum.ui.common

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.height
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.tell.A_TOAST_SHOWS
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.tell.MessageButton
import com.dewijones92.totum.tell.Teller
import com.dewijones92.totum.tell.theRestOfTheFailures
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EveryWordOfAMessageTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(Dispatchers.Main)
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val teller = Teller(scope, toast = {}, readingMs = { STAYS_MS }, rest = { app.theRestOfTheFailures(it) })
    private var pageTapped = 0
    private var undone = 0

    @After
    fun tearDown() = scope.cancel()

    private fun show(message: Message, letters: Float = 1f) {
        compose.setContent {
            TotumTheme {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, letters)) {
                    MessagesHere(teller, Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().testTag(PAGE).clickable { pageTapped++ })
                    }
                }
            }
        }
        compose.waitForIdle()
        teller.tell(message)
        waitForTheBar()
    }

    private fun waitForTheBar(there: Boolean = true) =
        compose.waitUntil(WAIT_MS) { (teller.showing.value != null) == there }.also { compose.waitForIdle() }

    private fun withUndo(words: String) = Message.Plain(words, "test", MessageButton("Undo") { undone++ })

    private fun bar() = compose.onNodeWithTag(MESSAGE_TAG)

    private fun layoutOf(words: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(words).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    @Test
    fun atTwiceTheLettersEveryWordOfALongFailureIsThere() {
        show(Message.Failure(LONG, "test"), letters = 2f)

        val words = layoutOf(LONG)

        assertFalse("cut short", words.hasVisualOverflow)
        assertTrue("more than the two lines of a toast: ${words.lineCount}", words.lineCount > 2)
        TestShots.take("message-at-twice-the-letters", withoutToasts = true)
    }

    @Test
    fun aReasonWithoutEndNeverCoversTheScreenAndItsButtonStaysInSight() {
        val endless = List(40) { "a reason from somewhere else that goes on and on" }.joinToString()
        show(withUndo(endless), letters = 2f)

        val screen = compose.onRoot().getUnclippedBoundsInRoot().height
        val bar = bar().getUnclippedBoundsInRoot().height

        assertTrue("the bar takes $bar of $screen", bar < screen * 0.7f)
        compose.onNodeWithText("Undo").assertIsDisplayed().performClick()
        waitForTheBar(there = false)
        assertEquals(1, undone)
    }

    @Test
    fun anUndoBehindTenFailuresIsNextAndTheLineForTheOthersIsLast() {
        var dark by mutableStateOf(false)
        var letters by mutableFloatStateOf(1f)
        compose.setContent {
            TotumTheme(darkTheme = dark) {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, letters)) {
                    Surface(Modifier.fillMaxSize()) {
                        MessagesHere(teller, Modifier.safeDrawingPadding().fillMaxSize()) {}
                    }
                }
            }
        }
        for (look in listOf("light", "dark-largest")) {
            dark = look.startsWith("dark")
            letters = if (look.endsWith("largest")) 2f else 1f
            teller.failed(LONG, Teller.PLAY_TAG)
            (2..10).forEach { teller.failed("❌ Couldn't play “Film $it”: there is nothing to play", Teller.PLAY_TAG) }
            teller.tell(withUndo("🗑️ Removed “A film”"))

            nowOnTheBar(LONG, "message-failure-$look")
            nowOnTheBar("🗑️ Removed “A film”", "message-undo-$look")
            nowOnTheBar("❌ Couldn't play “Film 10”: there is nothing to play", "message-newest-$look")
            nowOnTheBar("⚠️ 8 more could not be played", "message-more-$look")
            waitForTheBar(there = false)
        }
    }

    private fun nowOnTheBar(words: String, picture: String) {
        waitForTheBar()
        compose.onNodeWithText(words).assertIsDisplayed()
        TestShots.take(picture, withoutToasts = true)
        teller.putAway(checkNotNull(teller.showing.value))
    }

    @Test
    fun theLineForManyFailuresSaysHowManyAndFitsAToast() {
        val plays = app.theRestOfTheFailures(List(188) { Teller.PLAY_TAG })
        val mixed = app.theRestOfTheFailures(listOf(Teller.PLAY_TAG, "queue", "row"))

        assertEquals("⚠️ 188 more could not be played", plays)
        assertEquals("⚠️ 3 more did not work", mixed)
        listOf(plays, mixed).forEach { assertTrue(it, it.length <= A_TOAST_SHOWS) }
    }

    @Test
    fun aSwipePutsItAwayAndASmallMoveDoesNot() {
        show(withUndo("Removed"))

        bar().performTouchInput { swipe(center, center + Offset(width * 0.15f, 0f), durationMillis = 1_000) }
        compose.waitForIdle()
        assertEquals("Removed", teller.showing.value?.message?.words)

        bar().performTouchInput { swipeLeft() }
        waitForTheBar(there = false)
        assertEquals("putting it away is not its button", 0, undone)
    }

    @Test
    fun aTapBesideItReachesThePageAndATapOnItDoesNot() {
        show(Message.Failure("Could not", "test"))
        val bar = bar().getUnclippedBoundsInRoot()

        compose.onNodeWithTag(PAGE).performTouchInput {
            click(Offset(bar.left.toPx() / 2, (bar.top + bar.height / 2).toPx()))
        }
        compose.waitForIdle()
        assertEquals("beside it", 1, pageTapped)

        bar().performTouchInput { click() }
        compose.waitForIdle()
        assertEquals("on it", 1, pageTapped)
        assertEquals("Could not", teller.showing.value?.message?.words)
    }

    @Test
    fun aScreenReaderCanPutItAway() {
        show(Message.Failure("Could not", "test"))

        bar().performSemanticsAction(SemanticsActions.Dismiss)

        waitForTheBar(there = false)
    }

    private companion object {
        const val PAGE = "page"
        const val STAYS_MS = 60_000L
        const val WAIT_MS = 10_000L
        const val LONG = "❌ Couldn't play “A film that is gone”: YouTube gave no stream for it. Signing in usually " +
            "fixes this: Library → Account, or ask again tomorrow when it may be back."
    }
}
