package com.dewijones92.totum.browser.app

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import com.dewijones92.totum.browser.AdBlockerState
import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.TabKind
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.WebExtensionController
import java.net.InetAddress

internal abstract class BrowserTest(private val withUBlock: Boolean) {
    protected val news = FakeWeb { answer(it) }
    protected val home = FakeWeb { FakeWeb.page("inside the home", "a made-up router") }
    protected lateinit var screen: ActivityScenario<BrowserActivity>
    private lateinit var theEngineLooksUp: (String) -> GeckoResult<Array<InetAddress>>
    protected val browser: BrowserHome get() = app.home
    protected val page: Page get() = checkNotNull(browser.shelf.current)
    protected val title: String get() = browser.shelf.tabs.current?.title.orEmpty()

    protected abstract fun answer(path: String): MockResponse

    @Before
    fun openTheBrowser() {
        screen = ActivityScenario.launch(BrowserActivity::class.java)
        assumeTrue("an earlier test found that uBlock Origin does not start", uBlockStarts)
        uBlockStarts = false
        until("uBlock Origin is ready", SLOW_MS) { browser.guard.state == AdBlockerState.READY }
        uBlockStarts = true
        prefer("network.dns.localDomains", FakeWeb.NAMES.joinToString(","))
        prefer(Engine.COUNTS_AS_THE_INTERNET, "127.0.0.1:${news.port},${browser.guard.doorstep.place}")
        theEngineLooksUp = browser.guard.looksUp
        browser.guard.looksUp = { name ->
            if (name in FakeWeb.PUBLIC) GeckoResult.fromValue(FakeWeb.onTheInternet()) else theEngineLooksUp(name)
        }
        prefer("dom.disable_open_during_load", false)
        prefer("dom.securecontext.allowlist", FakeWeb.NEWS)
        prefer("media.devices.insecure.enabled", true)
        prefer("media.getusermedia.insecure.enabled", true)
        uBlock(withUBlock)
        onMain { TabKind.entries.forEach(browser.shelf::closeAll) }
    }

    @After
    fun closeTheBrowser() {
        onMain {
            browser.fullScreen(false)
            browser.keepScreenAwake(false)
            TabKind.entries.forEach(browser.shelf::closeAll)
        }
        uBlock(true)
        if (::theEngineLooksUp.isInitialized) browser.guard.looksUp = theEngineLooksUp
        screen.close()
        news.close()
        home.close()
    }

    protected fun open(address: String, kind: TabKind = TabKind.ORDINARY) = onMain {
        val page = checkNotNull(browser.shelf.newTab(kind))
        browser.shelf.go(page, checkNotNull(PageAddress.read(address)))
    }

    protected fun titleIs(expected: String) = until("the title is $expected") { title == expected }

    protected fun uBlock(on: Boolean, goesOn: Boolean = true) {
        val controller = Engine.runtime(app).webExtensionController
        val found = await { controller.list() }.orEmpty().single { it.id == UBlock.ID }
        if (found.metaData.enabled == on) return
        val source = WebExtensionController.EnableSource.APP
        await { if (on) controller.enable(found, source) else controller.disable(found, source) }
        until("uBlock Origin is on: $on", SLOW_MS) { (browser.guard.state == AdBlockerState.READY) == on }
        if (!on && goesOn) onMain { browser.guard.goOnWithout() }
    }

    protected fun whileUBlockKeepsItsFilters(look: () -> Unit) {
        if (!withUBlock) return look()
        val end = SystemClock.elapsedRealtime() + LISTS_MS
        while (SystemClock.elapsedRealtime() < end) {
            if (uBlockSays(browser.guard.ublock::saveItsFilters)) {
                look()
                if (uBlockSays(browser.guard.ublock::keepsItsFilters)) return
            }
            Thread.sleep(LIST_MS)
        }
        throw AssertionError("uBlock Origin kept no image of its filters for $LISTS_MS ms")
    }

    private fun uBlockSays(ask: ((Boolean) -> Unit) -> Unit): Boolean {
        var said: Boolean? = null
        onMain { ask { said = it } }
        until("uBlock Origin answered", SLOW_MS) { said != null }
        return said == true
    }

    private fun prefer(name: String, value: String) {
        await { GeckoPreferenceController.setGeckoPref(name, value, GeckoPreferenceController.PREF_BRANCH_USER) }
    }

    private fun prefer(name: String, value: Boolean) {
        await { GeckoPreferenceController.setGeckoPref(name, value, GeckoPreferenceController.PREF_BRANCH_USER) }
    }

    private companion object {
        const val LIST_MS = 1_000L
        const val LISTS_MS = 240_000L
        var uBlockStarts = true
    }
}
