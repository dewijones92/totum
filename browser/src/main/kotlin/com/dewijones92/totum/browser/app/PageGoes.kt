package com.dewijones92.totum.browser.app

import com.dewijones92.totum.browser.Asked
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import com.dewijones92.totum.browser.HomeAddress
import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.Passage
import com.dewijones92.totum.browser.Walls
import com.dewijones92.totum.browser.WhyNot
import com.dewijones92.totum.browser.happened
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.NavigationDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.WebRequestError
import java.net.InetAddress

internal class PageGoes(
    private val page: Page,
    private val guard: Guard,
    private val onPlace: () -> Unit,
    private val onNothing: () -> Unit,
    private val onNewWindow: () -> GeckoSession?,
) : NavigationDelegate {
    override fun onLocationChange(
        session: GeckoSession,
        url: String?,
        perms: List<ContentPermission>,
        hasUserGesture: Boolean,
    ) {
        if (guard.doorstep.isAt(url)) {
            page.standing.arrivesAt(guard.doorstep.numberIn(url) ?: UNKNOWN)
            return
        }
        page.isAt(PageAddress.read(url))
        page.hasPage = !url.isNullOrEmpty() && url != NOTHING
        onPlace()
        if (!page.hasPage) onNothing()
    }

    override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
        page.canGoBack = canGoBack
    }

    override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
        page.canGoForward = canGoForward
    }

    override fun onLoadRequest(
        session: GeckoSession,
        request: NavigationDelegate.LoadRequest,
    ): GeckoResult<AllowOrDeny> {
        val isOurOwn = request.isDirectNavigation && page.standing.waitsFor(guard.doorstep.numberIn(request.uri))
        if (isOurOwn) return GeckoResult.allow()
        val from = PageAddress.read(request.triggerUri) ?: page.lastAsked
        if (!mayGo(Asked(request.uri, from, request.isDirectNavigation))) return GeckoResult.deny()
        val to = PageAddress.read(request.uri)
        if (to != null && !request.isDirectNavigation && !page.mayLoad()) {
            page.refuse(to)
            return GeckoResult.deny()
        }
        page.goesTo(to)
        if (to == null) return GeckoResult.allow()
        if (isTrustedAndSentElsewhere(request, from, to)) {
            page.askAgain = to
            return GeckoResult.deny()
        }
        val asked = Asked(request.uri, from, byThePerson = request.isDirectNavigation)
        val isFirstInAWindow = page.isWindow && !page.hasPage && !page.standing.isThere
        val isLookedUp = isFirstInAWindow && Walls().mustBeLookedUp(asked, page.typed)
        return if (isLookedUp) onlyOnTheInternet(to) else GeckoResult.allow()
    }

    private fun onlyOnTheInternet(to: PageAddress): GeckoResult<AllowOrDeny> = guard.looksUp(to.host).then(
        { found -> answer(isOnTheInternet(to, found.orEmpty())) },
        { answer(isOnTheInternet(to, emptyArray())) },
    )

    private fun isOnTheInternet(to: PageAddress, found: Array<out InetAddress>): Boolean {
        val isHome = found.any(HomeAddress::isHome)
        if (isHome) BrowserLog.happened(Happened.WALL_HOME_NETWORK)
        if (page.lastAsked != to) return false
        when {
            isHome -> page.isStoppedAtTheHome()
            found.isEmpty() -> page.trouble = Trouble.NOT_FOUND
        }
        return found.isNotEmpty() && !isHome
    }

    private fun isTrustedAndSentElsewhere(
        request: NavigationDelegate.LoadRequest,
        from: PageAddress?,
        to: PageAddress,
    ): Boolean {
        if (request.isDirectNavigation) return false
        val isElsewhere = from == null || !from.isHome && from.host != to.host
        val isSentElsewhere = request.isRedirect && page.isTrusted && isElsewhere
        if (request.triggerUri != null || isSentElsewhere) page.isTrusted = false
        return isSentElsewhere
    }

    override fun onSubframeLoadRequest(
        session: GeckoSession,
        request: NavigationDelegate.LoadRequest,
    ): GeckoResult<AllowOrDeny> = answer(mayGo(Asked(request.uri, page.address, byThePerson = false)))

    override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
        if (uri.isNotEmpty() && !mayGo(Asked(uri, page.address, byThePerson = false))) return null
        if (!page.mayLoad()) {
            page.note = R.string.note_blocker_stopped
            return null
        }
        return onNewWindow()?.let { GeckoResult.fromValue(it) }
    }

    override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
        page.trouble = Trouble.of(error)
        page.failed(PageAddress.read(uri).takeUnless { guard.doorstep.isAt(uri) })
        page.isLoading = false
        BrowserLog.happened(Happened.PAGE_FAILED, error.code.toLong())
        return null
    }

    private fun judge(asked: Asked): Passage =
        if (guard.doorstep.isAt(asked.to)) {
            Passage.Refused(WhyNot.HOME_NETWORK)
        } else {
            Walls(guard.ublock.place).judge(asked)
        }

    private fun mayGo(asked: Asked): Boolean = when (val passage = judge(asked)) {
        Passage.Open -> true
        is Passage.Refused -> {
            BrowserLog.happened(passage.why.happened)
            page.note = when (passage.why) {
                WhyNot.HOME_NETWORK -> R.string.note_home
                WhyNot.ANOTHER_APP -> R.string.note_another_app
                WhyNot.NOT_A_PAGE -> R.string.note_not_a_page
            }
            false
        }
    }

    private fun answer(goes: Boolean): GeckoResult<AllowOrDeny> = if (goes) GeckoResult.allow() else GeckoResult.deny()

    companion object {
        const val NOTHING = "about:blank"
        private const val UNKNOWN = 0
    }
}
