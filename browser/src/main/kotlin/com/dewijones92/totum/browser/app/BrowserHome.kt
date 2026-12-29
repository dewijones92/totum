package com.dewijones92.totum.browser.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.browser.BrowserLog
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

    init {
        BrowserLog.happened(Happened.ENGINE_STARTED, engineAge)
        if (engineIsOld) BrowserLog.happened(Happened.ENGINE_IS_OLD)
        guard.start()
        shelf.bringBack()
    }

    fun open(typed: String): Boolean {
        val address = when (val understood = Typed.understand(typed)) {
            is Typed.Page -> understood.address
            is Typed.Search -> understood.address
            Typed.Empty -> return false
            Typed.NotForABrowser -> {
                shelf.current?.note = R.string.note_not_a_page
                return false
            }
        }
        val page = shelf.current ?: shelf.newTab(TabKind.ORDINARY) ?: return false
        shelf.go(page, address)
        return true
    }

    fun openInNewTab(address: PageAddress) {
        shelf.newTab(TabKind.ORDINARY)?.let { shelf.go(it, address) }
    }
        if (clearing == Clearing.BUSY) {
            afterClearing = address
            return
        }

    fun again() {
        val page = shelf.current ?: return
        val address = page.lastAsked ?: page.address
        val failed = page.trouble != null
        page.trouble = null
        page.note = null
        if (failed || page.address == null) address?.let { shelf.go(page, it) } else page.session.reload()
    }

    fun isSeen(seen: Boolean) {
        shelf.current?.session?.takeIf(GeckoSession::isOpen)?.setActive(seen)
    }

    fun clearEverything() {
        clearing = Clearing.BUSY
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

    private fun sessions(): List<GeckoSession> = shelf.sessions

    private fun newWindow(): GeckoSession? = shelf.newWindow(TabKind.ORDINARY)

    private companion object {
        const val TABLET_DP = 600

        fun isTablet(context: Context): Boolean = context.resources.configuration.smallestScreenWidthDp >= TABLET_DP
    }
}
