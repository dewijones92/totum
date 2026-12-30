package com.dewijones92.totum.browser.app

import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebResponse
import java.io.IOException

internal class PageShows(
    private val page: Page,
    private val onTitle: (String) -> Unit,
    private val onClose: () -> Unit,
    private val onStopped: () -> Unit,
    private val onBackOnTheDoorstep: () -> Unit,
) : GeckoSession.ContentDelegate, GeckoSession.ProgressDelegate {
    override fun onTitleChange(session: GeckoSession, title: String?) = onTitle(title.orEmpty())

    override fun onCloseRequest(session: GeckoSession) = onClose()

    override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
        page.isFullScreen = fullScreen
    }

    override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
        try {
            response.body?.close()
        } catch (_: IOException) {
            BrowserLog.happened(Happened.PAGE_FAILED)
        }
        BrowserLog.happened(Happened.FILE_REFUSED)
        page.note = R.string.note_download
    }

    override fun onCrash(session: GeckoSession) = gone()

    override fun onKill(session: GeckoSession) = gone()

    override fun onPageStart(session: GeckoSession, url: String) {
        page.leaveWishes()
        page.isLoading = true
        if (url != PageGoes.NOTHING) page.trouble = null
        page.sentOn.begins(aPage = url != PageGoes.NOTHING)
        page.progress = 0
        page.isSecure = false
    }

    override fun onPageStop(session: GeckoSession, success: Boolean) {
        page.isLoading = false
        if (page.goesOn()) return
        if (page.standing.isBack || page.isReadyToGoOn) return onBackOnTheDoorstep()
        if (page.address != null) page.sentOn.ends()
        val wantedTheHome = page.note == R.string.note_home || page.note == R.string.note_this_device
        if ((page.standing.isThere || !page.hasPage) && wantedTheHome) page.isStoppedAtTheHome()
        onStopped()
    }

    override fun onProgressChange(session: GeckoSession, progress: Int) {
        page.progress = progress
    }

    override fun onSecurityChange(
        session: GeckoSession,
        securityInfo: GeckoSession.ProgressDelegate.SecurityInformation,
    ) {
        page.isSecure = securityInfo.isSecure
    }

    private fun gone() {
        BrowserLog.happened(Happened.PAGE_CRASHED)
        page.isLoading = false
        page.standing.goesElsewhere()
        page.isFullScreen = false
        page.leaveWishes()
        page.questions.clear()
        page.trouble = Trouble.CRASHED
    }
}
