package com.dewijones92.totum.tv

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import com.dewijones92.totum.common.Diag
import kotlin.math.roundToInt

internal class TvVolume(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val steps = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    private val main = Handler(Looper.getMainLooper())
    private var player: Player? = null

    @Volatile private var own = 1f

    @Volatile private var silentAtStep: Int? = null

    private val soundsAgain = object : Runnable {
        override fun run() {
            val silentAt = silentAtStep ?: return
            val step = step()
            if (step == silentAt) {
                main.postDelayed(this, LOOK_AGAIN_MS)
            } else {
                Diag.log(TAG, "dewidebug the TV was turned from $silentAt to $step, so there is sound again")
                silentAtStep = null
                applyTo(player)
            }
        }
    }

    fun applyTo(player: Player?) {
        this.player = player
        player?.volume = when {
            audio.isVolumeFixed -> own
            silentAtStep != null -> 0f
            else -> 1f
        }
    }

    fun percent(): Int = when {
        audio.isVolumeFixed -> (own * WHOLE).roundToInt()
        else -> step().let { if (it == silentAtStep) 0 else it * WHOLE / steps }
    }

    fun set(percent: Int) {
        val part = percent / WHOLE.toFloat()
        if (audio.isVolumeFixed) own = part else ask((part * steps).roundToInt())
        applyTo(player)
    }

    private fun ask(step: Int) {
        main.removeCallbacks(soundsAgain)
        turn(step)
        if (step == 0 && step() == steps) turn(steps - 1)
        silentAtStep = step().takeIf { step == 0 && it > 0 }
        silentAtStep?.let {
            Diag.log(TAG, "dewidebug the TV stays at $it of $steps, so the player itself is silent")
            main.postDelayed(soundsAgain, LOOK_AGAIN_MS)
        }
    }

    private fun turn(step: Int) {
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0) }
            .onFailure { Diag.warn(TAG, "dewidebug the TV did not let its volume be set to $step of $steps", it) }
    }

    private fun step(): Int = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    private companion object {
        const val TAG = "tv-player"
        const val WHOLE = 100
        const val LOOK_AGAIN_MS = 500L
    }
}
