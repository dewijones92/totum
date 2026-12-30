package com.dewijones92.totum.karaoke

import android.content.Context
import com.dewijones92.totum.R
import com.dewijones92.totum.data.net.fetchBytes
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.SongTracks
import com.dewijones92.totum.playback.decodedPiece
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import okhttp3.OkHttpClient
import java.io.File

internal fun songVolumesFor(c: AppContainer, context: Context, client: OkHttpClient) = SongVolumes(
    karaoke = c.karaoke,
    maker = SongTracksMaker(
        dir = songTracksDir(context),
        ending = SongTracks.FILE_ENDING,
        fetch = { address -> client.fetchBytes(address, atMost = LARGEST_PIECE) },
        decode = ::decodedPiece,
    ),
    player = ThisPhonesPlayer(c),
    operations = c.operations,
    metered = { c.networkHealth.now().metered },
    label = context.getString(R.string.karaoke_parts),
)

internal fun songTracksDir(context: Context) = File(context.cacheDir, "song-tracks")

private const val LARGEST_PIECE = 20L shl 20

private class ThisPhonesPlayer(private val c: AppContainer) : SongPlayer {
    private val controller get() = c.playbackController

    override val playing: Flow<MediaItemId?>
        get() = combine(controller.state, controller.playsOn) { state, elsewhere ->
            state?.takeIf { it.isPlaying && elsewhere == null }?.itemId
        }.distinctUntilChanged()

    override fun offer(item: MediaItemId, file: File?) = SongTracks.offer(item, file)

    override fun playsParts(item: MediaItemId) = controller.playsOn.value == null && SongTracks.plays(item)

    override fun setVolumes(volumes: TrackVolumes) {
        SongTracks.volumes = volumes
    }

    override suspend fun startAgain(item: MediaItemId) {
        val now = controller.state.value
        if (now?.itemId == item && now.isPlaying && controller.playsOn.value == null) {
            c.playbackQueue.switchCurrentMode(item)
        }
    }
}
