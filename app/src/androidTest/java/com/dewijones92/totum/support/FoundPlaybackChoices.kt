package com.dewijones92.totum.support

import android.content.Context
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.playback.SharedPrefsPlaybackSpeedStore
import com.dewijones92.totum.playback.SharedPrefsVolumeBoostStore
import com.dewijones92.totum.playback.VolumeBoost
import kotlinx.coroutines.runBlocking

internal data class FoundPlaybackChoices(val speed: Float, val skipSilence: Boolean, val boost: VolumeBoost) {

    fun putBack(app: AppContainer, context: Context): String? {
        val now = take(context)
        if (now == this) return null
        val controller = app.playbackController
        controller.setSpeed(speed)
        controller.setSkipSilence(skipSilence)
        controller.setVolumeBoost(boost)
        if (!waitFor(context)) {
            runBlocking {
                SharedPrefsPlaybackSpeedStore(context).save(speed)
                SharedPrefsPlaybackSpeedStore(context).saveSkipSilence(skipSilence)
                SharedPrefsVolumeBoostStore(context).save(boost)
            }
        }
        return "saved choices are ${take(context)} but were $this".takeUnless { take(context) == this }
    }

    private fun waitFor(context: Context): Boolean {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (take(context) != this) {
            if (System.currentTimeMillis() > deadline) return false
            Thread.sleep(POLL_MS)
        }
        return true
    }

    companion object {
        private const val WAIT_MS = 3_000L
        private const val POLL_MS = 100L

        fun take(context: Context): FoundPlaybackChoices = runBlocking {
            val speeds = SharedPrefsPlaybackSpeedStore(context)
            FoundPlaybackChoices(
                speed = speeds.speed(),
                skipSilence = speeds.skipSilence(),
                boost = SharedPrefsVolumeBoostStore(context).boost(),
            )
        }
    }
}
