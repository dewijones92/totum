package com.dewijones92.totum.tv

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.TvFace

internal class TvFront(private val context: Context, private val notes: TvNotes) {
    private val main = Handler(Looper.getMainLooper())
    private var waiting: ((Boolean) -> Unit)? = null
    private var cameByItself = false
    private var goesBack: Runnable? = null

    private var stepsBack: () -> Unit = {}

    @Volatile var visible = false
        private set

    fun show(then: (Boolean) -> Unit) {
        if (visible) return then(true)
        Diag.log(TAG, "dewidebug something is sent while Totum TV is not on the screen; waking the TV and opening it")
        waiting = then
        wake()
        runCatching {
            context.startActivity(
                Intent(context, TvActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }.onFailure { Diag.warn(TAG, "dewidebug Totum TV could not come to the front", it) }
        main.postDelayed({ if (waiting === then) answer(false) }, OPENS_MS)
    }

    fun shown(stepsBack: () -> Unit) {
        this.stepsBack = stepsBack
        visible = true
        cameByItself = waiting != null
        notes.opened()
        if (waiting != null) answer(true)
    }

    fun touched() {
        if (cameByItself) Diag.log(TAG, "dewidebug somebody uses the remote here, so Totum TV keeps the screen")
        cameByItself = false
        stay()
    }

    fun hidden() {
        visible = false
        stepsBack = {}
        cameByItself = false
        stay()
    }

    fun follow(face: TvFace) {
        val restsAfterMs = restsAfterMs(face)
        if (!cameByItself || restsAfterMs == null) return stay()
        if (goesBack != null && restsAfterMs > 0) return
        stay()
        goesBack = Runnable {
            goesBack = null
            Diag.log(TAG, "dewidebug nothing plays any more, so the screen goes back to what was there")
            stepsBack()
        }.also { main.postDelayed(it, restsAfterMs) }
    }

    private fun stay() {
        goesBack?.let(main::removeCallbacks)
        goesBack = null
    }

    private fun answer(there: Boolean) {
        val then = waiting ?: return
        waiting = null
        Diag.log(TAG, "dewidebug Totum TV ${if (there) "is" else "did not get"} on the screen")
        if (!there) notes.couldNotOpen()
        then(there)
    }

    private fun wake() {
        val power = context.getSystemService(PowerManager::class.java)
        if (power.isInteractive) return
        @Suppress("DEPRECATION")
        val wakes = PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP
        runCatching { power.newWakeLock(wakes, "totum:tv").acquire(WAKE_MS) }
            .onFailure { Diag.warn(TAG, "dewidebug the TV could not be woken", it) }
    }

    private companion object {
        const val TAG = "tv-receiver"
        const val OPENS_MS = 6_000L
        const val WAKE_MS = 10_000L
    }
}

internal fun restsAfterMs(face: TvFace): Long? = when (face) {
    is TvFace.Waiting -> 0L
    is TvFace.Ready -> RESTS_MS.takeUnless { face.coming }
    is TvFace.Playing -> RESTS_MS.takeIf { !face.coming && (face.now.ended || face.now.failure != null) }
    is TvFace.Pairing, is TvFace.Asking -> null
}

private const val RESTS_MS = 30_000L
