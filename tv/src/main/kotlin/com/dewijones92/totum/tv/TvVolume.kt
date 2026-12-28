package com.dewijones92.totum.tv

import android.content.Context
import android.media.AudioManager
import androidx.media3.common.Player
import com.dewijones92.totum.common.Diag
import kotlin.math.roundToInt

internal class TvVolume(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val steps = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    @Volatile private var own = 1f

    fun applyTo(player: Player) {
        if (audio.isVolumeFixed) player.volume = own
    }

    fun percent(): Int = if (audio.isVolumeFixed) {
        (own * WHOLE).roundToInt()
    } else {
        audio.getStreamVolume(AudioManager.STREAM_MUSIC) * WHOLE / steps
    }

    fun set(percent: Int, player: Player?) {
        if (audio.isVolumeFixed) {
            own = percent / WHOLE.toFloat()
            player?.volume = own
        } else {
            val step = (percent * steps / WHOLE.toFloat()).roundToInt()
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0) }
                .onFailure { Diag.warn("tv-player", "dewidebug the TV did not let its volume be set", it) }
        }
    }

    private companion object {
        const val WHOLE = 100
    }
}
