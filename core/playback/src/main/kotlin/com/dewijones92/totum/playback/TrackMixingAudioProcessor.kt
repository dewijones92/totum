package com.dewijones92.totum.playback

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.extractors.SONG_TRACKS_LABEL
import com.dewijones92.totum.karaoke.FourTracks
import com.dewijones92.totum.karaoke.TrackMix
import com.dewijones92.totum.karaoke.TrackVolumes
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Mixes a song's [FourTracks] down to left and right. First in the chain: what follows never sees four channels. */
@OptIn(markerClass = [UnstableApi::class])
@UnstableApi
internal open class TrackMixingAudioProcessor(
    /** Read for each buffer, so that a person hears a change while it plays. */
    private val volumes: () -> TrackVolumes = { SongTracks.volumes },
) : BaseAudioProcessor() {

    /** Whether the sound that is configured next is such a file; [TracksKnownSink] knows it by its label. */
    var nextHasTracks: Boolean = false

    private var mix: TrackMix? = null
    private var input = ShortArray(0)
    private var output = ShortArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val mixes = nextHasTracks && inputAudioFormat.channelCount == FourTracks.CHANNELS &&
            inputAudioFormat.encoding == ENCODING_16BIT
        if (!mixes) return AudioProcessor.AudioFormat.NOT_SET
        val rate = inputAudioFormat.sampleRate
        Diag.log("karaoke", "dewidebug the parts of a song are mixed at $rate Hz, ${volumes()}")
        return AudioProcessor.AudioFormat(rate, 2, ENCODING_16BIT)
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        mix = if (isActive) TrackMix(inputAudioFormat.sampleRate, volumes()) else null
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frames = inputBuffer.remaining() / (FourTracks.CHANNELS * Short.SIZE_BYTES)
        if (frames == 0) return
        val samples = frames * FourTracks.CHANNELS
        if (input.size < samples) {
            input = ShortArray(samples)
            output = ShortArray(frames * 2)
        }
        inputBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(input, 0, samples)
        inputBuffer.position(inputBuffer.position() + samples * Short.SIZE_BYTES)
        checkNotNull(mix) { "mixed before it was flushed" }.mix(input, frames, volumes(), output)
        val bytes = frames * 2 * Short.SIZE_BYTES
        val mixed = replaceOutputBuffer(bytes).order(ByteOrder.LITTLE_ENDIAN)
        mixed.asShortBuffer().put(output, 0, frames * 2)
        mixed.position(bytes)
        mixed.flip()
    }

    override fun onReset() {
        mix = null
        input = ShortArray(0)
        output = ShortArray(0)
    }

    private companion object {
        /** `C.ENCODING_PCM_16BIT`. */
        const val ENCODING_16BIT = 2
    }
}

/** Tells the [mixer] what it is about to get: a processor sees the number of channels, but not what they hold. */
@OptIn(markerClass = [UnstableApi::class])
@UnstableApi
internal class TracksKnownSink(sink: AudioSink, private val mixer: TrackMixingAudioProcessor) :
    ForwardingAudioSink(sink) {

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        mixer.nextHasTracks = inputFormat.label == SONG_TRACKS_LABEL
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }
}
