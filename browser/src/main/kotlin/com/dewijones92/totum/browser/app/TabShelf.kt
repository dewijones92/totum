package com.dewijones92.totum.browser.app

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import com.dewijones92.totum.browser.KeptTabs
import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.TabId
import com.dewijones92.totum.browser.TabKind
import com.dewijones92.totum.browser.Tabs
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
import org.mozilla.geckoview.GeckoSessionSettings.USER_AGENT_MODE_MOBILE

internal class TabShelf(
    private val runtime: GeckoRuntime,
    private val prefs: SharedPreferences,
    private val guard: Guard,
    private val isTablet: Boolean,
) {
    private val pages = mutableStateMapOf<TabId, Page>()
    val lost = LostPages(isStillThere = { pages[it.tab] === it }, askOnceMore = ::go)

    var tabs by mutableStateOf(Tabs())
        private set

    val current: Page? get() = tabs.chosen?.let(pages::get)

    val hasPrivateTabs: Boolean get() = tabs.of(TabKind.PRIVATE).isNotEmpty()

    val awake: List<Page> get() = pages.values.toList()

    fun bringBack() {
        tabs = KeptTabs.read(prefs.getString(KEPT, null))
        tabs.chosen?.let(::choose)
    }

    fun newTab(kind: TabKind): Page? = newPage(kind)?.also {
        it.session.open(runtime)
        show(it)
    }

    fun newWindow(kind: TabKind): GeckoSession? = newPage(kind, isWindow = true)?.also(::show)?.session

    fun choose(id: TabId) {
        val tab = tabs.all.firstOrNull { it.id == id } ?: return
        change(tabs.chosen(id))
        val known = pages[id]
        val page = known ?: make(id, tab.kind).also { it.session.open(runtime) }
        show(page)
        if (known == null) tab.address?.let { go(page, it) }
    }

    fun close(id: TabId) {
        forget(id)
        change(tabs.closed(id))
        BrowserLog.happened(Happened.TAB_CLOSED)
        tabs.chosen?.let(::choose)
    }

    fun closeAll(kind: TabKind) {
        tabs.of(kind).forEach { forget(it.id) }
        change(tabs.closedAll(kind))
        BrowserLog.happened(if (kind == TabKind.PRIVATE) Happened.PRIVATE_TABS_CLOSED else Happened.TAB_CLOSED)
        tabs.chosen?.let(::choose)
    }

    fun go(page: Page, address: PageAddress) {
        page.lastAsked = address
        page.isOnItsWay = true
        page.askAgain = null
        guard.ask(page.tab, address)
    }

    fun load(tab: TabId, address: PageAddress) {
        val page = pages[tab] ?: return
        BrowserLog.happened(Happened.PAGE_OPENED)
        if (!page.session.isOpen) {
            page.standing.goesElsewhere()
            page.session.open(runtime)
        }
        page.open(address, guard.doorstep)
    }

    private fun newPage(kind: TabKind, isWindow: Boolean = false): Page? {
        if (tabs.isFull) {
            BrowserLog.happened(Happened.TAB_REFUSED_TOO_MANY)
            current?.note = R.string.note_too_many_tabs
            return null
        }
        BrowserLog.happened(if (kind == TabKind.PRIVATE) Happened.PRIVATE_TAB_OPENED else Happened.TAB_OPENED)
        change(tabs.opened(kind, from = tabs.chosen.takeIf { isWindow }))
        return make(checkNotNull(tabs.chosen), kind, isWindow)
    }

    private fun make(id: TabId, kind: TabKind, isWindow: Boolean = false): Page {
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(kind == TabKind.PRIVATE)
            .suspendMediaWhenInactive(true)
            .userAgentMode(if (isTablet) USER_AGENT_MODE_DESKTOP else USER_AGENT_MODE_MOBILE)
            .build()
        val page = Page(id, GeckoSession(settings), isWindow, mayLoad = guard::mayOpen)
        val shows = PageShows(
            page = page,
            onTitle = { if (!page.standing.isThere) note(page, it) },
            onClose = { close(id) },
            onStopped = {
                lost.looksSoon(page)
                page.askAgain?.takeIf { pages[id] === page }?.let { go(page, it) }
            },
            onBackOnTheDoorstep = {
                page.isBackOnTheDoorstep()?.let {
                    note(page, title = "")
                    go(page, it)
                }
            },
        )
        page.session.navigationDelegate = PageGoes(
            page = page,
            guard = guard,
            onPlace = { note(page, null) },
            onNothing = { lost.looksLater(page) },
            onNewWindow = { newWindow(kind) },
        )
        page.session.contentDelegate = shows
        page.session.progressDelegate = shows
        page.session.permissionDelegate = PageWishes(page)
        page.session.promptDelegate = PageAsks(page)
        guard.ublock.watch(page.session)
        pages[id] = page
        return page
    }

    private fun note(page: Page, title: String?) = change(
        tabs.changed(page.tab) { it.copy(address = page.address ?: it.address, title = title ?: it.title) },
    )

    private fun show(page: Page) {
        pages.values.filter { it.session.isOpen }.forEach { if (it !== page) runtime.isActive(it.session, false) }
        if (page.trouble != Trouble.CRASHED) runtime.isActive(page.session, true)
    }

    private fun forget(id: TabId) {
        guard.forget(id)
        pages.remove(id)?.let {
            guard.ublock.forget(it.session)
            it.session.close()
        }
    }

    private fun change(next: Tabs) {
        tabs = next
        prefs.edit { putString(KEPT, KeptTabs.write(next)) }
    }

    private companion object {
        const val KEPT = "tabs"
    }
}

private fun GeckoRuntime.isActive(session: GeckoSession, active: Boolean) {
    session.setActive(active)
    webExtensionController.setTabActive(session, active)
}
