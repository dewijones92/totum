package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.LocalCopy
import com.dewijones92.totum.domain.PlayRoute
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.listensWithThePictureOff
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher

internal class QueueArming(
    private val controller: PlaybackController,
    private val launcher: VideoPlaybackLauncher,
    private val skipsOf: suspend (PlayableItem) -> List<SkipSegment>?,
) {

    suspend fun arm(
        queued: PlayableItem,
        route: PlayRoute,
        onDisk: LocalCopy?,
        sound: ArmedSound,
        allowStream: Boolean,
    ): Boolean {
        val id = queued.item.id.value
        if (!allowStream && !route.isFromDisk()) {
            Diag.log("gapless", "not arming $id: it would stream, and this network is metered")
            return false
        }
        Diag.log("gapless", "arming $id -> ${route.describe()}")
        return when (route) {
            is PlayRoute.File -> {
                controller.armNext(
                    route.playable.item,
                    queued.pillar,
                    skipSegments = onDisk?.skipSegments.orEmpty(),
                    localPath = route.path,
                    subtitles = onDisk?.captions.orEmpty(),
                    audioOnly = route.audioOnly,
                )
                true
            }
            is PlayRoute.VideoStream -> launcher.arm(
                route.playable.item,
                route.watchUrl,
                audioOnly = sound.pictureRefused
            )
            is PlayRoute.AudioStream -> {
                val skips = if (route.fromHome) skipsOf(queued).orEmpty() else emptyList()
                val withoutPicture = queued.listensWithThePictureOff(route, sound.listening)
                val subtitles = launcher.captionsBeside.of(route, queued, withoutPicture)
                Diag.log(
                    "gapless",
                    "dewidebug $id streams directly [listening=${sound.listening} pictureTrackOff=$withoutPicture " +
                        "captions=${subtitles.joinToString { it.languageCode }.ifEmpty { "none" }} " +
                        "toSkip=${skips.size} fromHome=${route.fromHome}]",
                )
                controller.armNext(
                    route.playable.item,
                    queued.pillar,
                    skipSegments = skips,
                    subtitles = subtitles,
                    audioOnly = withoutPicture,
                    picture = route.picture,
                )
                true
            }
            is PlayRoute.External, is PlayRoute.Refused, is PlayRoute.KaraokeStream -> false
        }
    }
}

internal data class ArmedSound(val pictureRefused: Boolean, val listening: Boolean)

internal fun PlayRoute.isFromDisk(): Boolean = this is PlayRoute.VideoFile || this is PlayRoute.AudioFile
