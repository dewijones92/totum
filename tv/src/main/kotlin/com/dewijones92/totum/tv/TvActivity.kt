package com.dewijones92.totum.tv

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvKey
import com.dewijones92.totum.theme.TotumTheme

class TvActivity : ComponentActivity() {
    private val home: TvHome get() = (application as TvApp).home
    private var touched by mutableLongStateOf(0L)
    private var backAt by mutableLongStateOf(0L)
    private var allowed by mutableStateOf(true)
    private var stepsBack = false
    private val asking = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        if (it) home.mayUseTheNetwork()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        allowed = mayUseTheNetwork()
        if (!allowed && savedInstanceState == null) ask()
        setContent {
            BackHandler(enabled = home.face !is TvFace.Waiting, onBack = ::back)
            TotumTheme(darkTheme = true) {
                TvScreen(
                    face = home.face,
                    player = home.player.exo,
                    network = if (allowed) home.network else TvNetwork.NOT_ALLOWED,
                    touchedAtMs = touched,
                    backAtMs = backAt,
                    ready = home.ready,
                    others = home.others,
                    onAllow = ::ask,
                    onForgetEverything = home.receiver::forgetEverything,
                    onForgetPhone = home.receiver::forget,
                    onForget = home.receiver.others::forget,
                    onAnswer = home.receiver.others::answer,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        stepsBack = false
        home.front.shown {
            stepsBack = true
            moveTaskToBack(true)
        }
    }

    override fun onResume() {
        super.onResume()
        allowed = mayUseTheNetwork()
        home.open(TvHome.For.THE_SCREEN)
        home.ready.settle("Totum TV is on the screen")
    }

    override fun onStop() {
        super.onStop()
        home.front.hidden()
        val asleep = !getSystemService(PowerManager::class.java).isInteractive
        when {
            isFinishing -> home.close(TvHome.For.THE_SCREEN)
            isChangingConfigurations || stepsBack || home.face !is TvFace.Playing -> Unit
            asleep -> home.receiver.leave()
            else -> {
                Diag.log(TAG, "dewidebug something else is on the screen, so nothing plays on unseen: paused")
                home.player.pause()
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!home.ready.opensThePage && !stepsBack) home.close(TvHome.For.THE_SCREEN)
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) home.front.touched()
        val face = home.face
        if (face is TvFace.Waiting) return super.dispatchKeyEvent(event)
        val key = KEYS[event.keyCode].takeIf { face is TvFace.Playing }
        val stop = event.keyCode == KeyEvent.KEYCODE_MEDIA_STOP
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            touched = SystemClock.uptimeMillis()
            when {
                stop -> home.receiver.leave()
                key != null -> home.receiver.press(key)
            }
        }
        return stop || key != null || super.dispatchKeyEvent(event)
    }

    private fun back() {
        val now = SystemClock.uptimeMillis()
        home.front.touched()
        touched = now
        if (home.face !is TvFace.Playing || now - backAt < TvTimes.BACK_AGAIN_MS) {
            backAt = 0L
            home.receiver.leave()
        } else {
            backAt = now
        }
    }

    private fun mayUseTheNetwork(): Boolean = Build.VERSION.SDK_INT < ANDROID_17 ||
        checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    private fun ask() {
        if (Build.VERSION.SDK_INT >= ANDROID_17) asking.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
    }

    private companion object {
        const val TAG = "tv-receiver"
        const val ANDROID_17 = 37
        val KEYS = mapOf(
            KeyEvent.KEYCODE_DPAD_CENTER to TvKey.PLAY_PAUSE,
            KeyEvent.KEYCODE_ENTER to TvKey.PLAY_PAUSE,
            KeyEvent.KEYCODE_SPACE to TvKey.PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to TvKey.PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY to TvKey.PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE to TvKey.PAUSE,
            KeyEvent.KEYCODE_DPAD_LEFT to TvKey.BACK,
            KeyEvent.KEYCODE_MEDIA_REWIND to TvKey.BACK,
            KeyEvent.KEYCODE_DPAD_RIGHT to TvKey.FORWARD,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD to TvKey.FORWARD,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS to TvKey.PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_NEXT to TvKey.NEXT,
        )
    }
}
