package com.dewijones92.totum.browser.app

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.browser.AdBlockerState
import com.dewijones92.totum.common.Diag
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

internal class UBlock(
    private val runtime: GeckoRuntime,
    private val onState: (AdBlockerState) -> Unit,
    private val onNewTab: () -> GeckoSession?,
    private val onCloseTab: (GeckoSession) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val tooLate = Runnable { settle(AdBlockerState.FAILED) }
    private var extension: WebExtension? = null
    private var everywhere: WebExtension.Action? = null
    private var port: WebExtension.Port? = null
    private var onSaved: (Boolean) -> Unit = {}
    private val buttons = mutableStateMapOf<GeckoSession, WebExtension.Action>()

    var state by mutableStateOf(AdBlockerState.STARTING)
        private set

    var startedFromItsImage = false
        private set

    var popup by mutableStateOf<GeckoSession?>(null)
        private set

    val place: String? get() = extension?.metaData?.baseUrl

    private val actions = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(from: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            if (session == null) everywhere = action else buttons[session] = action
        }

        override fun onTogglePopup(from: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession> {
            closePopup()
            val session = GeckoSession()
            session.contentDelegate = object : GeckoSession.ContentDelegate {
                override fun onCloseRequest(session: GeckoSession) = closePopup()
            }
            session.open(runtime)
            popup = session
            return GeckoResult.fromValue(session)
        }
    }

    private val tabs = object : WebExtension.TabDelegate {
        override fun onNewTab(
            source: WebExtension,
            createDetails: WebExtension.CreateTabDetails,
        ): GeckoResult<GeckoSession>? {
            closePopup()
            return onNewTab()?.let { GeckoResult.fromValue(it) }
        }

        override fun onOpenOptionsPage(source: WebExtension) {
            val session = onNewTab() ?: return
            session.open(runtime)
            source.metaData.optionsPageUrl?.let(session::loadUri)
        }
    }

    private val talk = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, from: WebExtension.Port) {
            if (from !== port) return
            val said = message as? JSONObject
            if (said?.optInt("n") == SAVES) {
                onSaved(said.optBoolean("saved"))
                return
            }
            val ready = said?.optBoolean("ready") == true
            startedFromItsImage = said?.optBoolean("fromImage") == true
            Diag.log("browser", "dewidebug uBlock Origin answered [ready=$ready from its image=$startedFromItsImage]")
            settle(if (ready) AdBlockerState.READY else AdBlockerState.FAILED)
        }

        override fun onDisconnect(from: WebExtension.Port) {
            if (from !== port) return
            port = null
            Diag.warn("browser", "dewidebug uBlock Origin stopped, so new pages wait for it")
            waitForIt()
        }
    }

    private val bridge = object : WebExtension.MessageDelegate {
        override fun onConnect(connected: WebExtension.Port) {
            port = connected
            connected.setDelegate(talk)
            connected.askWhetherReady()
        }
    }

    fun start() {
        waitForIt()
        port?.askWhetherReady()
        val controller = runtime.webExtensionController
        controller.ensureBuiltIn(PLACE, ID).whenDone(
            { found ->
                when {
                    found == null -> settle(AdBlockerState.FAILED)
                    found.metaData.allowedInPrivateBrowsing -> attach(found)
                    else -> controller.setAllowedInPrivateBrowsing(found, true).whenDone(
                        { allowed -> if (allowed == null) settle(AdBlockerState.FAILED) else attach(allowed) },
                        ::failed,
                    )
                }
            },
            ::failed,
        )
    }

    fun watch(session: GeckoSession) {
        extension?.let {
            session.webExtensionController.setActionDelegate(it, actions)
            session.webExtensionController.setTabDelegate(it, closesTabs)
        }
    }

    fun forget(session: GeckoSession) {
        buttons -= session
    }

    fun blockedOn(session: GeckoSession): String = buttons[session]?.badgeText.orEmpty()

    fun press(session: GeckoSession) {
        val general = everywhere
        val here = buttons[session]
        when {
            here != null && general != null -> here.withDefault(general).click()
            else -> (here ?: general)?.click()
        }
    }

    fun openSettings() {
        extension?.let(tabs::onOpenOptionsPage)
    }

    fun saveItsFilters(onSaved: (Boolean) -> Unit) = askAboutItsImage("save", onSaved)

    fun keepsItsFilters(onSaved: (Boolean) -> Unit) = askAboutItsImage("kept", onSaved)

    private fun askAboutItsImage(what: String, onSaved: (Boolean) -> Unit) {
        this.onSaved = onSaved
        port?.ask(SAVES, what) ?: onSaved(false)
    }

    fun closePopup() {
        popup?.close()
        popup = null
    }

    internal val closesTabs = object : WebExtension.SessionTabDelegate {
        override fun onCloseTab(source: WebExtension?, session: GeckoSession): GeckoResult<AllowOrDeny> {
            main.post { onCloseTab(session) }
            return GeckoResult.allow()
        }
    }

    private fun attach(found: WebExtension) {
        extension = found
        found.setActionDelegate(actions)
        found.tabDelegate = tabs
        found.setMessageDelegate(bridge, "totum")
    }

    private fun failed(why: Throwable?) {
        Diag.warn("browser", "dewidebug uBlock Origin could not be put in", why)
        settle(AdBlockerState.FAILED)
    }

    private fun waitForIt() {
        settle(AdBlockerState.STARTING)
        main.postDelayed(tooLate, LONGEST_START_MS)
    }

    private fun settle(next: AdBlockerState) {
        main.removeCallbacks(tooLate)
        state = next
        onState(next)
    }

    companion object {
        const val ID = "uBlock0@raymondhill.net"
        private const val PLACE = "resource://android/assets/ubo/"
        private const val LONGEST_START_MS = 90_000L
        private const val SAVES = 2
    }
}

private fun WebExtension.Port.askWhetherReady() = ask(1, "ready")

private fun WebExtension.Port.ask(number: Int, what: String) =
    postMessage(JSONObject().put("n", number).put("what", what))
