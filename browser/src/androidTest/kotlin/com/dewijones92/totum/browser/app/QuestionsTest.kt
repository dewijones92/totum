package com.dewijones92.totum.browser.app

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.browser.TabKind
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

internal class QuestionsTest : BrowserTest(withUBlock = true) {
    @get:Rule
    val compose = createEmptyComposeRule()

    override fun answer(path: String): MockResponse = FakeWeb.page("quiet", "<h1>Made-up news</h1>")

    @Test
    fun theKeyboardForgetsWhatIsTypedInAQuestionOfAPrivateTab() {
        val field = hasSetTextAction() and hasAnyAncestor(isDialog())
        listOf(TabKind.ORDINARY, TabKind.PRIVATE).forEach { kind ->
            ask(kind, Question.Write("news.example", "Your made-up name?", null, "", {}, {}))
            focusAndWaitForKeyboard(field, expectPrivate = kind == TabKind.PRIVATE)
            onMain { page.answered(page.questions.first()) }
        }
    }

    @Test
    fun aChoiceThatCannotBeChangedStaysChosen() {
        var answered: List<String>? = null
        val fixed = Choice("a", "Made-up A", 0, chosen = true, enabled = false)
        val free = Choice("b", "Made-up B", 0, chosen = false, enabled = true)
        ask(TabKind.ORDINARY, Question.Choose("Which?", listOf(fixed, free), many = true, { answered = it }, {}))
        press(hasText(app.getString(R.string.ask_ok)))
        until("it was answered") { answered != null }
        assertEquals(listOf("a"), answered)
    }

    @Test
    fun aWishOfAPageThatIsGoneIsRefusedAndNoLongerAsked() {
        var isLeft = false
        ask(TabKind.ORDINARY, Question.MayIt(R.string.ask_cookies, "other.example", {}, { isLeft = true }))
        onMain { browser.open(news.at("/next")) }
        until("the wish is gone") { isLeft && page.questions.isEmpty() }
    }

    private fun ask(kind: TabKind, question: Question) {
        open(news.at("/quiet"), kind)
        titleIs("quiet")
        until("the page is there") { !page.isLoading }
        onMain { page.ask(question) }
    }

    private fun focusAndWaitForKeyboard(field: SemanticsMatcher, expectPrivate: Boolean) {
        compose.waitUntil(PAGE_MS) { compose.onAllNodes(field).fetchSemanticsNodes().size == 1 }
        val deadline = SystemClock.uptimeMillis() + PAGE_MS
        var nextTapAt = 0L
        var lastAsked: Int? = null
        while (SystemClock.uptimeMillis() < deadline) {
            compose.waitForIdle()
            val now = SystemClock.uptimeMillis()
            val focused = compose.onAllNodes(field and isFocused()).fetchSemanticsNodes().isNotEmpty()
            if (!focused || now >= nextTapAt) {
                compose.onNode(field).performClick()
                compose.waitForIdle()
                nextTapAt = SystemClock.uptimeMillis() + RETRY_FOCUS_MS
            }
            val asked = currentKeyboardImeOptions()
            lastAsked = asked
            if (focused && asked != null) {
                val forgets = asked and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
                if (forgets == expectPrivate) return
            }
            Thread.sleep(POLL_MS)
        }
        throw AssertionError("keyboard imeOptions did not match private=$expectPrivate: $lastAsked")
    }

    private fun press(what: SemanticsMatcher) {
        compose.waitUntil(PAGE_MS) { compose.onAllNodes(what).fetchSemanticsNodes().size == 1 }
        compose.onNode(what).performClick()
    }

    /**
     * Reads only the live EditorInfo (`mCurAttribute` / `mInputEditorInfo`), ignoring `StartInputHistory`
     * entries left behind by earlier tests in the same run (which caused Android 8 to report old private-tab
     * `imeOptions` during ordinary-tab checks).
     */
    private fun currentKeyboardImeOptions(): Int? {
        val told = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("dumpsys input_method")
        val text = ParcelFileDescriptor.AutoCloseInputStream(told).bufferedReader().use { it.readText() }
        val match = CURRENT_OPTIONS.findAll(text).lastOrNull() ?: OPTIONS.findAll(text).lastOrNull()
        return match?.groupValues?.get(1)?.toLong(HEX)?.toInt()
    }

    private companion object {
        const val HEX = 16
        const val RETRY_FOCUS_MS = 1_000L
        const val POLL_MS = 200L
        val CURRENT_OPTIONS = Regex("(?:mCurAttribute|mInputEditorInfo)[^\\n]*\\n?[^\\n]*imeOptions=0x([0-9a-f]+)")
        val OPTIONS = Regex("imeOptions=0x([0-9a-f]+)")
    }
}
