package com.dewijones92.totum.browser.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Door
import com.dewijones92.totum.browser.DoorAnswer
import com.dewijones92.totum.browser.happened
import com.dewijones92.totum.theme.TotumTheme

class BrowserActivity : ComponentActivity() {
    private val home: BrowserHome get() = (application as BrowserApp).home
    private var door by mutableStateOf<DoorAnswer?>(null)
    private var askedFor: String? = null
    private var isSeen = false
    private var knocks = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        askedFor = if (savedInstanceState == null) pageOf(intent) else savedInstanceState.getString(ASKED_FOR)
        setContent {
            TotumTheme {
                val isOpen = door is DoorAnswer.Open
                val full = isOpen && home.modes.isFullScreen(home.shelf.current?.isFullScreen == true)
                val awake = isOpen && home.modes.keepScreenAwake
                LaunchedEffect(isOpen && home.shelf.hasPrivateTabs) {
                    hideFromTheOverview(isOpen && home.shelf.hasPrivateTabs)
                }
                LaunchedEffect(full) { showTheBarsOfAndroid(!full) }
                LaunchedEffect(awake) { keepScreenAwake(awake) }
                if (isOpen) {
                    BackHandler(onBack = ::back)
                    BrowserScreen(home)
                } else {
                    DoorScreen(door as? DoorAnswer.Shut, onAgain = ::knock, onWithoutThePage = ::knockWithoutThePage)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        askedFor = pageOf(intent)
        if (isSeen) knock()
    }

    override fun onStart() {
        super.onStart()
        isSeen = true
        knock()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(ASKED_FOR, askedFor)
    }

    override fun onStop() {
        isSeen = false
        if (door is DoorAnswer.Open) home.isSeen(false)
        super.onStop()
    }

    private fun knock() {
        val knock = ++knocks
        if (door !is DoorAnswer.Open) door = null
        (application as BrowserApp).asksForTheKidLock { says ->
            if (isSeen && knock == knocks) answered(Door.answer(says, askedFor))
        }
    }

    private fun answered(answer: DoorAnswer) {
        BrowserLog.happened(answer.happened)
        if (answer !is DoorAnswer.Open && door is DoorAnswer.Open) home.isSeen(false)
        door = answer
        if (answer is DoorAnswer.Open) {
            askedFor = null
            home.isSeen(true)
            answer.page?.let(home::openInNewTab)
        }
    }

    private fun knockWithoutThePage() {
        askedFor = null
        knock()
    }

    private fun pageOf(intent: Intent?): String? = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.dataString.orEmpty()
        Intent.ACTION_SEND -> Door.pageIn(intent.getStringExtra(Intent.EXTRA_TEXT)).orEmpty()
        else -> null
    }

    private fun back() {
        val page = home.shelf.current
        when {
            page?.isFullScreen == true -> page.session.exitFullScreen()
            home.modes.userFullScreen -> home.fullScreen(false)
            page == null -> moveTaskToBack(true)
            page.mayGoBack -> home.back()
            home.shelf.tabs.all.size > 1 -> home.shelf.close(page.tab)
            else -> moveTaskToBack(true)
        }
    }

    private fun hideFromTheOverview(hide: Boolean) {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> setRecentsScreenshotEnabled(!hide)
            hide -> window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            else -> window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun keepScreenAwake(awake: Boolean) {
        if (awake) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        window.decorView.keepScreenOn = awake
    }

    private fun showTheBarsOfAndroid(show: Boolean) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        if (show) {
            bars.show(WindowInsetsCompat.Type.systemBars())
        } else {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private companion object {
        const val ASKED_FOR = "asked-for"
    }
}
