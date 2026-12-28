package com.dewijones92.totum.tv

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import com.dewijones92.totum.playback.cast.control.CannotPlay.Part

@OptIn(UnstableApi::class)
internal class DecodersInOrder(
    context: Context,
    private val avoided: AvoidedDecoders,
    private val listeners: Array<AudioProcessor> = emptyArray(),
) : DefaultRenderersFactory(context) {
    @Volatile var speed = 1f

    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
        setEnableDecoderFallback(true)
        setMediaCodecSelector { kind, secure, tunneling ->
            MediaCodecSelector.DEFAULT.getDecoderInfos(kind, secure, tunneling)
                .filterNot { avoided.avoids(it.mimeType, it.name) }
                .sortedByDescending { it.hardwareAccelerated }
        }
    }

    override fun getCodecAdapterFactory(): MediaCodecAdapter.Factory {
        val factory = super.getCodecAdapterFactory()
        return MediaCodecAdapter.Factory { asked ->
            avoided.opens(asked.codecInfo.mimeType, asked.codecInfo.name)
            factory.createAdapter(asked)
        }
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink = PassesOnWhatItMay(
        DefaultAudioSink.Builder(context)
            .setAudioProcessors(listeners)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .build(),
    )

    private fun mayNotPassOn(format: Format): Boolean {
        val kind = format.sampleMimeType
        return when {
            kind == null || kind == MimeTypes.AUDIO_RAW -> false
            avoided.avoids(kind, AvoidedDecoders.PASSED_ON) -> true
            else -> speed != 1f && FfmpegLibrary.supportsFormat(kind)
        }
    }

    private inner class PassesOnWhatItMay(sink: AudioSink) : ForwardingAudioSink(sink) {
        override fun supportsFormat(format: Format): Boolean = !mayNotPassOn(format) && super.supportsFormat(format)

        override fun getFormatSupport(format: Format): Int =
            if (mayNotPassOn(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)
    }
}

@OptIn(UnstableApi::class)
internal class DecoderTrouble(
    val part: Part,
    val format: Format,
    val tooMuch: Boolean,
    val decoders: List<Pair<String, String>>,
)

@OptIn(UnstableApi::class)
internal fun PlaybackException.decoderTrouble(): DecoderTrouble? {
    val error = this as? ExoPlaybackException ?: return null
    val format = error.rendererFormat ?: return null
    val kind = format.sampleMimeType
    val decoders = generateSequence(error.cause) { it.cause }.flatMap { it.decodersAtFault() }.toList()
    val part = when {
        decoders.isEmpty() && error.errorCode !in DECODING -> null
        MimeTypes.isVideo(kind) -> Part.PICTURE
        MimeTypes.isAudio(kind) -> Part.SOUND
        else -> null
    }
    return part?.let {
        DecoderTrouble(it, format, error.rendererFormatSupport == C.FORMAT_EXCEEDS_CAPABILITIES, decoders)
    }
}

@OptIn(UnstableApi::class)
private fun Throwable.decodersAtFault(): List<Pair<String, String>> = when (this) {
    is DecoderInitializationException ->
        generateSequence(this) { it.fallbackDecoderInitializationException }
            .mapNotNull { it.codecInfo.named() }
            .toList()
    is MediaCodecDecoderException -> listOfNotNull(codecInfo.named())
    is AudioSink.InitializationException -> format.passedOn()
    is AudioSink.WriteException -> format.passedOn()
    is AudioSink.ConfigurationException -> format.passedOn()
    else -> emptyList()
}

@OptIn(UnstableApi::class)
private fun MediaCodecInfo?.named(): Pair<String, String>? = this?.let { it.mimeType to it.name }

@OptIn(UnstableApi::class)
internal fun Format.kindsOfDecoder(): List<String> =
    listOfNotNull(sampleMimeType, MediaCodecUtil.getAlternativeCodecMimeType(this))

@OptIn(UnstableApi::class)
private fun Format.passedOn(): List<Pair<String, String>> =
    listOfNotNull(sampleMimeType?.takeIf { it != MimeTypes.AUDIO_RAW }?.let { it to AvoidedDecoders.PASSED_ON })
