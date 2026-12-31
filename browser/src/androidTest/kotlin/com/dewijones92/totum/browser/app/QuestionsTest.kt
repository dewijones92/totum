package com.dewijones92.totum.browser.app

import android.os.ParcelFileDescriptor
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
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
            press(field)
            compose.waitUntil(PAGE_MS) {
                val asked = whatTheKeyboardWasAsked()
                val forgets = asked.any { it and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0 }
                asked.isNotEmpty() && forgets == (kind == TabKind.PRIVATE)
            }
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

    private fun press(what: SemanticsMatcher) {
        compose.waitUntil(PAGE_MS) { compose.onAllNodes(what).fetchSemanticsNodes().size == 1 }
        compose.onNode(what).performClick()
    }

    private fun whatTheKeyboardWasAsked(): List<Int> {
        val told = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("dumpsys input_method")
        val text = ParcelFileDescriptor.AutoCloseInputStream(told).bufferedReader().use { it.readText() }
        return OPTIONS.findAll(text).map { it.groupValues[1].toLong(HEX).toInt() }.toList()
    }

    private companion object {
        const val HEX = 16
        val OPTIONS = Regex("imeOptions=0x([0-9a-f]+)")
    }
}
