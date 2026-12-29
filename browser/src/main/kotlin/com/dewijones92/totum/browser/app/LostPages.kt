package com.dewijones92.totum.browser.app

import android.os.Handler
import android.os.Looper
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import com.dewijones92.totum.browser.PageAddress

internal class LostPages(
    private val isStillThere: (Page) -> Boolean,
    private val askOnceMore: (Page, PageAddress) -> Unit,
) {
    private val later = Handler(Looper.getMainLooper())
    var patienceMs = PATIENCE_MS

    fun looksSoon(page: Page) = looks(page, SETTLES_MS)

    fun looksLater(page: Page) = looks(page, patienceMs)

    private fun looks(page: Page, afterMs: Long) {
        if (!page.sentOn.mayBeLost) return
        val sending = page.sentOn.sending
        later.postDelayed({ lookNow(page, sending) }, afterMs)
    }

    private fun lookNow(page: Page, sending: Int) {
        val address = page.takeIf(isStillThere)?.cameToNothing(sending) ?: return
        BrowserLog.happened(Happened.PAGE_CAME_TO_NOTHING)
        askOnceMore(page, address)
    }

    private companion object {
        const val SETTLES_MS = 1_500L
        const val PATIENCE_MS = 20_000L
    }
}
