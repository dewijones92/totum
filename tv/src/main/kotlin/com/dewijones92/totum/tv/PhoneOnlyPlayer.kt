package com.dewijones92.totum.tv

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.extractors.totumExtractors
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.tv.HomeKey
import com.dewijones92.totum.playback.cast.tv.TvLoad
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
internal fun phoneOnlyPlayer(
    context: Context,
    decoders: RenderersFactory,
    phone: () -> WhereFrom?,
): ExoPlayer = ExoPlayer.Builder(context, decoders)
    .setMediaSourceFactory(filesFrom(phoneOnly(phone)))
    .setLoadControl(
        DefaultLoadControl.Builder()
            .setTargetBufferBytes(bufferBytes(context))
            .setPrioritizeTimeOverSizeThresholds(false)
            .build(),
    )
    .setAudioAttributes(
        AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
        true,
    )
    .build()
    .apply {
        trackSelectionParameters = trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }

@OptIn(UnstableApi::class)
internal class AnyWebAddress {
    private val sources by lazy { filesFrom(OkHttpDataSource.Factory(client().build())) }

    fun sourceOf(load: TvLoad): MediaSource {
        val list = load.mime?.let { mime ->
            when (mime) {
                in DlnaControl.HLS_MIMES -> MimeTypes.APPLICATION_M3U8
                Http.MPD -> MimeTypes.APPLICATION_MPD
                else -> null
            }
        }
        return sources.createMediaSource(MediaItem.Builder().setUri(load.url).setMimeType(list).build())
    }
}

/** The one place that a load may be fetched from. What opens home is said there and nowhere else. */
internal class WhereFrom(val authority: String?, val home: HomeKey?)

internal class NotFromThePhone(host: String?) : IOException("not an address of the phone: $host")

@OptIn(UnstableApi::class)
private fun phoneOnly(phone: () -> WhereFrom?): DataSource.Factory {
    val client = client().followRedirects(false).followSslRedirects(false).build()
    return ResolvingDataSource.Factory(OkHttpDataSource.Factory(client)) { asked ->
        val from = phone()
        if (from?.authority == null || asked.uri.encodedAuthority != from.authority) {
            throw NotFromThePhone(asked.uri.host)
        }
        val key = from.home?.takeIf { asked.uri.toString().startsWith("${it.address}/") }
        if (key == null) asked else asked.withAdditionalHeaders(mapOf(HomeServerAuth.HEADER to key.token))
    }
}

@OptIn(UnstableApi::class)
private fun filesFrom(source: DataSource.Factory) = DefaultMediaSourceFactory(source, totumExtractors())

private fun client() = OkHttpClient.Builder()
    .connectTimeout(CONNECT_S, TimeUnit.SECONDS)
    .readTimeout(READ_S, TimeUnit.SECONDS)

private fun bufferBytes(context: Context): Int =
    context.getSystemService(ActivityManager::class.java).memoryClass / BUFFER_SHARE * MB

private const val CONNECT_S = 10L
private const val READ_S = 40L
private const val BUFFER_SHARE = 3
private const val MB = 1024 * 1024
