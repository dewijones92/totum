package com.dewijones92.totum.browser.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.BrowserModes
import com.dewijones92.totum.browser.EngineAge
import com.dewijones92.totum.browser.Happened
import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.TabId
import com.dewijones92.totum.browser.TabKind
import com.dewijones92.totum.browser.Typed
import com.dewijones92.totum.common.Diag
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.StorageController
import java.time.LocalDate

internal class BrowserHome(app: Application) {
    enum class Clearing { NOT_ASKED, ASKED, BUSY, DONE, FAILED }

    private val leftovers = Leftovers(app)
    private val prefs = app.getSharedPreferences("totum-browser", Context.MODE_PRIVATE)
    private val runtime = Engine.runtime(app)
    private var afterClearing: PageAddress? = null
    val guard: Guard = Guard(runtime, ::load, ::sessions, ::newWindow, ::closeTabOf)
    val shelf: TabShelf = TabShelf(runtime, prefs, guard, isTablet = isTablet(app))
    val engineAge: Long? = EngineAge.daysOld(BuildConfig.ENGINE, LocalDate.now())
    val engineIsOld: Boolean = EngineAge.isOld(BuildConfig.ENGINE, LocalDate.now())

    var clearing by mutableStateOf(Clearing.NOT_ASKED)
    var modes by mutableStateOf(BrowserModes(keepScreenAwake = prefs.getBoolean(KEEP_SCREEN_AWAKE, false)))
        private set

    init {
        BrowserLog.happened(Happened.ENGINE_STARTED, engineAge)
        if (engineIsOld) BrowserLog.happened(Happened.ENGINE_IS_OLD)
        guard.start()
        shelf.bringBack()
    }

    fun open(typed: String): Boolean {
        val understood = Typed.understand(typed)
        if (understood == Typed.Empty) return false
        val page = shelf.current ?: shelf.newTab(TabKind.ORDINARY) ?: return false
        val address = when (understood) {
            is Typed.Page -> understood.address
            is Typed.Search -> understood.address
            Typed.Empty, Typed.NotForABrowser -> {
                page.note = R.string.note_not_a_page
                return false
            }
        }
        page.typed = address
        shelf.go(page, address)
        return true
    }

    fun openInNewTab(address: PageAddress) {
        if (clearing == Clearing.BUSY) {
            afterClearing = address
            return
        }
        shelf.newTab(TabKind.ORDINARY)?.let { shelf.go(it, address) }
    }

    fun again() {
        val page = shelf.current ?: return
        val next = page.refused ?: page.lastAsked.takeIf { page.isToBeAskedAgain }
        if (next == null) return page.loadsAgain()
        page.goesTo(next)
        shelf.go(page, next)
    }

    fun back() {
        shelf.current?.back()
    }

    fun forward() {
        shelf.current?.forward()
    }

    fun isSeen(seen: Boolean) {
        shelf.current?.session?.takeIf(GeckoSession::isOpen)?.setActive(seen)
    }

    fun keepScreenAwake(awake: Boolean) {
        if (modes.keepScreenAwake == awake) return
        modes = modes.withKeepScreenAwake(awake)
        prefs.edit { putBoolean(KEEP_SCREEN_AWAKE, awake) }
        BrowserLog.happened(if (awake) Happened.SCREEN_AWAKE_ON else Happened.SCREEN_AWAKE_OFF)
    }

    fun fullScreen(fullScreen: Boolean) {
        if (modes.userFullScreen == fullScreen) return
        modes = modes.withUserFullScreen(fullScreen)
        BrowserLog.happened(if (fullScreen) Happened.FULL_SCREEN_ON else Happened.FULL_SCREEN_OFF)
    }

    fun clearEverything() {
        clearing = Clearing.BUSY
        modes = BrowserModes()
        TabKind.entries.forEach(shelf::closeAll)
        val editor = prefs.edit()
        val tabsAreGone = editor.clear().commit()
        runtime.storageController.clearData(StorageController.ClearFlags.ALL).whenDone(
            { leftovers.sweep { isClean -> cleared(isClean && tabsAreGone) } },
            {
                Diag.warn("browser", "dewidebug not everything could be cleared", it)
                cleared(isClean = false)
            },
        )
    }

    private fun cleared(isClean: Boolean) {
        BrowserLog.happened(if (isClean) Happened.CLEARED else Happened.CLEAR_FAILED)
        clearing = if (isClean) Clearing.DONE else Clearing.FAILED
        afterClearing?.let(::openInNewTab)
        afterClearing = null
    }

    private fun load(tab: TabId, address: PageAddress) = shelf.load(tab, address)

    private fun sessions(): List<GeckoSession> = shelf.awake.map(Page::session)

    private fun closeTabOf(session: GeckoSession) {
        shelf.awake.firstOrNull { it.session === session }?.let { shelf.close(it.tab) }
    }

    private fun newWindow(): GeckoSession? = if (clearing == Clearing.BUSY) null else shelf.newWindow(TabKind.ORDINARY)

    private companion object {
        const val TABLET_DP = 600
        const val KEEP_SCREEN_AWAKE = "keep_screen_awake"

        fun isTablet(context: Context): Boolean = context.resources.configuration.smallestScreenWidthDp >= TABLET_DP
    }
}
