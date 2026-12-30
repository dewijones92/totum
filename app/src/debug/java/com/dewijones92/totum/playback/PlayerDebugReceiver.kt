package com.dewijones92.totum.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SourceId

class PlayerDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as TotumApplication).container
        if (intent.action == ACTION_PLAY_STREAM) play(container.playbackController, intent) else set(container, intent)
        Diag.log("soak", "mark=${intent.getStringExtra("mark")} ${stateOf(container.playbackController)}")
    }

    private fun play(controller: PlaybackController, intent: Intent) {
        val url = intent.getStringExtra("url") ?: return Diag.warn("soak", "no url to play")
        val id = intent.getStringExtra("id") ?: url
        Diag.log("soak", "play $id")
        controller.play(
            item = MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("soak"),
                title = id,
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of(url),
            ),
            kind = if (intent.getBooleanExtra("video", false)) MediaKind.VIDEO else MediaKind.PODCAST,
            audioUrl = intent.getStringExtra("audioUrl")?.let(HttpUrl::of),
            skipSegments = emptyList(),
            subtitles = emptyList(),
        )
    }

    private fun set(container: AppContainer, intent: Intent) {
        val controller = container.playbackController
        if (intent.getBooleanExtra("clearQueue", false)) container.playbackQueue.clear()
        intent.ifSaid("autoPlayNext") { container.appPreferences.setAutoPlayNext(it) }
        intent.ifSaid("autoDownloadQueue") { container.appPreferences.setAutoDownloadQueue(it) }
        intent.ifSaid("skipSilence") { controller.setSkipSilence(it) }
        if (intent.hasExtra("speed")) controller.setSpeed(intent.getFloatExtra("speed", 1f))
        if (intent.hasExtra("seekTo")) controller.seekTo(intent.getLongExtra("seekTo", 0))
        intent.ifSaid("playing") { controller.setPlaying(it) }
    }

    private fun Intent.ifSaid(name: String, act: (Boolean) -> Unit) {
        if (hasExtra(name)) act(getBooleanExtra(name, false))
    }

    private fun stateOf(controller: PlaybackController): String {
        val state = controller.state.value ?: return "nothing loaded, connected=${controller.player != null}"
        return "item=${state.itemId.value} at=${controller.player?.currentPosition ?: state.positionMs} " +
            "of=${state.durationMs} playing=${state.isPlaying} buffering=${state.isBuffering} ended=${state.hasEnded} " +
            "speed=${state.speed} skipSilence=${state.skipSilence} video=${state.hasVideo} parked=${state.picturePark}"
    }

    private companion object {
        const val ACTION_PLAY_STREAM = "com.dewijones92.totum.DEBUG_PLAY_STREAM"
    }
}
