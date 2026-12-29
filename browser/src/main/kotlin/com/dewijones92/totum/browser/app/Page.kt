package com.dewijones92.totum.browser.app

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.TabId
import org.mozilla.geckoview.GeckoSession

internal class Page(val tab: TabId, val session: GeckoSession, private val isWindow: Boolean = false) {
    var address by mutableStateOf<PageAddress?>(null)
    var progress by mutableIntStateOf(0)
    var isLoading by mutableStateOf(false)
    var isSecure by mutableStateOf(false)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var isFullScreen by mutableStateOf(false)
    var trouble by mutableStateOf<Trouble?>(null)
    var hasPage by mutableStateOf(false)
    var typed: PageAddress? = null
    var isTrusted = false
    var askAgain: PageAddress? = null
    var refused: PageAddress? = null
        private set
    val questions = mutableStateListOf<Question>()
    var lastAsked by mutableStateOf<PageAddress?>(null)

    @get:StringRes
    var note by mutableStateOf<Int?>(null)

    val isEmpty: Boolean get() = !isWindow && !hasPage && lastAsked == null && !isLoading

    val isStuck: Boolean get() = trouble != null && trouble != Trouble.CRASHED && hasPage

    val mayGoBack: Boolean get() = isStuck || canGoBack

    fun goesTo(next: PageAddress?) {
        lastAsked = next
        askAgain = null
        refused = null
        trouble = null
        note = null
    }

    fun refuse(next: PageAddress) {
        refused = next
        note = R.string.note_blocker_stopped
    }

    fun back() {
        note = null
        if (isStuck) {
            trouble = null
            lastAsked = address
        } else {
            isTrusted = true
            session.goBack()
        }
    }

    fun forward() {
        note = null
        trouble = null
        isTrusted = true
        session.goForward()
    }

    fun ask(question: Question) {
        questions += question
    }

    fun answered(question: Question) {
        questions -= question
    }

    fun changed(old: Question, new: Question) {
        val at = questions.indexOf(old)
        if (at >= 0) questions[at] = new
    }

    fun leaveWishes() {
        questions.filterIsInstance<Question.MayIt>().forEach {
            it.leave()
            answered(it)
        }
    }
}
