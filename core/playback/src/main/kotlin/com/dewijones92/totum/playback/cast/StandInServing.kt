package com.dewijones92.totum.playback.cast

import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag

/** Lets a debug build ask for what a TV of some model would be sent, with no TV there. */
@UnstableApi
internal fun CastStandIn.serveFrom(streams: CastStreams, status: CastStatus, playing: () -> MediaItem?) {
    serveCurrent = serve@{ model, url ->
        if (model == "none") {
            status.connected(null)
            streams.stopAll()
            return@serve null
        }
        if (model != null) status.connected(CastTv("stand-in $model", standInScreen(model)))
        val item = url?.let { MediaItem.Builder().setMediaId("standin-${it.hashCode()}").setUri(it).build() }
            ?: playing()
        item?.let(streams::urlFor).also {
            Diag.log("cast", "dewidebug stand-in serving ${item?.mediaId} as $model: $it")
        }
    }
}
