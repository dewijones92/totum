package com.dewijones92.totum.browser.app

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Doorstep
import com.dewijones92.totum.browser.Happened
import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.SentOn
import com.dewijones92.totum.browser.StandingOnTheDoorstep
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
    val standing = StandingOnTheDoorstep()
    val sentOn = SentOn()
    var isOnItsWay = false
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

    val isToBeAskedAgain: Boolean get() = trouble != null || address == null || standing.isThere

    val mayGoBack: Boolean get() = canGoBack || isStuck && !standing.isThere

    fun open(address: PageAddress, doorstep: Doorstep) {
        isTrusted = address == typed || address.isHome
        next = null
        sentOn.ends()
        when {
            isTrusted -> {
                sentOn.goesElsewhere()
                standing.goesElsewhere()
                session.loadUri(address.whole)
            }
            standing.takesUp(address) -> goesOnTo(address)
            else -> {
                val hasAPlace = standing.hasAPlaceFor(address) || sentOn.isAskedAgain(address)
                val flags = if (hasAPlace) GeckoSession.LOAD_FLAGS_REPLACE_HISTORY else 0
                next = address
                openedAt = SystemClock.elapsedRealtime()
                val blank = doorstep.address + standing.numberFor(address)
                session.load(GeckoSession.Loader().uri(blank).flags(flags))
            }
        }
    }

    fun goesOn(): Boolean {
        val address = next?.takeIf { it == standing.standsFor } ?: return false
        next = null
        BrowserLog.happened(Happened.DOORSTEP_PASSED_AFTER_MS, SystemClock.elapsedRealtime() - openedAt)
        goesOnTo(address)
        return true
    }

    fun isBackOnTheDoorstep(): PageAddress? {
        val stoodFor = standing.standsFor
        typed = null
        address = stoodFor
        lastAsked = stoodFor
        if (stoodFor == null) hasPage = false
        return stoodFor
    }

    fun isAt(place: PageAddress?) {
        standing.leaves(forAPage = place != null)
        address = place
        if (place == null || isOnItsWay && place.host != lastAsked?.host) return
        lastAsked = place
        isOnItsWay = false
    }

    fun failed(place: PageAddress?) {
        if (!isOnItsWay && place != null) lastAsked = place
        isOnItsWay = false
    }

    fun goesTo(next: PageAddress?) {
        lastAsked = next
        isOnItsWay = true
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
        leavesWhatWasAsked()
        if (isStuck) {
            trouble = null
            lastAsked = address
            if (standing.isThere) session.goBack()
        } else {
            isTrusted = true
            session.goBack()
        }
    }

    fun forward() {
        leavesWhatWasAsked()
        trouble = null
        isTrusted = true
        session.goForward()
    }

    private fun leavesWhatWasAsked() {
        sentOn.goesElsewhere()
        note = null
        next = null
        refused = null
        isOnItsWay = false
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

internal fun Page.isStoppedAtTheHome() {
    trouble = Trouble.HOME
    note = null
    isLoading = false
}

internal fun Page.cameToNothing(sending: Int): PageAddress? {
    val isEmpty = address == null && trouble == null && refused == null && note == null
    return if (isEmpty) sentOn.asksAgain(sending) else null
}

private fun Page.goesOnTo(address: PageAddress) {
    sentOn.goes(address)
    val asFromOutside = GeckoSession.LOAD_FLAGS_EXTERNAL or GeckoSession.LOAD_FLAGS_REPLACE_HISTORY
    session.load(GeckoSession.Loader().uri(address.whole).flags(asFromOutside))
}
