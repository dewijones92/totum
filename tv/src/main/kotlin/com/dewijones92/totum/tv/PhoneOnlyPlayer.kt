package com.dewijones92.totum.tv

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
internal fun phoneOnlyPlayer(context: Context, phone: () -> String?): ExoPlayer = ExoPlayer.Builder(context)
    .setMediaSourceFactory(DefaultMediaSourceFactory(phoneOnly(phone)))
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

internal class NotFromThePhone(host: String?) : IOException("not an address of the phone: $host")

@OptIn(UnstableApi::class)
private fun phoneOnly(phone: () -> String?): DataSource.Factory {
    val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(CONNECT_S, TimeUnit.SECONDS)
        .readTimeout(READ_S, TimeUnit.SECONDS)
        .build()
    return ResolvingDataSource.Factory(OkHttpDataSource.Factory(client)) { asked ->
        if (asked.uri.encodedAuthority != phone()) throw NotFromThePhone(asked.uri.host)
        asked
    }
}

private fun bufferBytes(context: Context): Int =
    context.getSystemService(ActivityManager::class.java).memoryClass / BUFFER_SHARE * MB

private const val CONNECT_S = 10L
private const val READ_S = 40L
private const val BUFFER_SHARE = 3
private const val MB = 1024 * 1024
