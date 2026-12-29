package com.dewijones92.totum.browser.app

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.TabId
import org.mozilla.geckoview.GeckoSession

internal class Page(val tab: TabId, val session: GeckoSession, val isWindow: Boolean = false) {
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
    var isOnTheDoorstep = false
    private var next: PageAddress? = null
    private var openedAt = 0L
    var refused: PageAddress? = null
        private set
    val questions = mutableStateListOf<Question>()
    var lastAsked by mutableStateOf<PageAddress?>(null)

    @get:StringRes
    var note by mutableStateOf<Int?>(null)

    val isEmpty: Boolean get() = !isWindow && !hasPage && lastAsked == null && !isLoading

    val isStuck: Boolean get() = trouble != null && trouble != Trouble.CRASHED && hasPage

    val mayGoBack: Boolean get() = isStuck || canGoBack

    fun open(address: PageAddress, doorstep: String) {
        isTrusted = address == typed || address.isHome
        next = address.takeUnless { isTrusted }
        isOnTheDoorstep = false
        openedAt = SystemClock.elapsedRealtime()
        session.loadUri(if (isTrusted) address.whole else doorstep)
    }

    fun goesOn(): Boolean {
        val address = next?.takeIf { isOnTheDoorstep } ?: return false
        next = null
        BrowserLog.happened(Happened.DOORSTEP_PASSED_AFTER_MS, SystemClock.elapsedRealtime() - openedAt)
        val asFromOutside = GeckoSession.LOAD_FLAGS_EXTERNAL or GeckoSession.LOAD_FLAGS_REPLACE_HISTORY
        session.load(GeckoSession.Loader().uri(address.whole).flags(asFromOutside))
        return true
    }

    fun isStoppedAtTheHome() {
        trouble = Trouble.HOME
        note = null
        isLoading = false
    }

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
        next = null
        if (isStuck) {
            trouble = null
            lastAsked = address
            if (isOnTheDoorstep) session.goBack()
        } else {
            isTrusted = true
            session.goBack()
        }
    }

    fun forward() {
        note = null
        next = null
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
