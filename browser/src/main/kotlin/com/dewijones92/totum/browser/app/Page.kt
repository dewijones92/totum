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

internal class Page(val tab: TabId, val session: GeckoSession) {
    var address by mutableStateOf<PageAddress?>(null)
    var progress by mutableIntStateOf(0)
    var isLoading by mutableStateOf(false)
    var isSecure by mutableStateOf(false)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var isFullScreen by mutableStateOf(false)
    var trouble by mutableStateOf<Trouble?>(null)
    val questions = mutableStateListOf<Question>()
    var lastAsked by mutableStateOf<PageAddress?>(null)

    @get:StringRes
    var note by mutableStateOf<Int?>(null)

    val isEmpty: Boolean get() = address == null && lastAsked == null && !isLoading

    fun back() {
        note = null
        session.goBack()
    }

    fun forward() {
        note = null
        session.goForward()
    }

    fun ask(question: Question) {
        questions += question
    }

    fun answered(question: Question) {
        questions -= question
    }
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
