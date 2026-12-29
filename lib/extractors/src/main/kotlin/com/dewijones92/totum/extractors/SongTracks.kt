package com.dewijones92.totum.extractors

import android.net.Uri
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.TrackOutput

/** The label of a sound whose channels are the parts of a song, and not loudspeakers. */
public const val SONG_TRACKS_LABEL: String = "totum-song-tracks"

/** The end of the name of a file with such a sound. Only Totum writes them, into its own cache. */
public const val SONG_TRACKS_ENDING: String = ".tracks.wav"

internal fun Uri.hasSongTracks(): Boolean =
    scheme in setOf("file", null) && lastPathSegment?.endsWith(SONG_TRACKS_ENDING) == true

@UnstableApi
internal class LabelsSongTracks(inner: Extractor) : DelegatingExtractor(inner) {
    override fun init(output: ExtractorOutput) = inner.init(
        object : ForwardingExtractorOutput(output) {
            override fun track(id: Int, type: Int): TrackOutput = Labelling(super.track(id, type))
        },
    )
}

@UnstableApi
private class Labelling(private val out: TrackOutput) : TrackOutput {
    override fun format(format: Format) = out.format(format.buildUpon().setLabel(SONG_TRACKS_LABEL).build())

    override fun durationUs(durationUs: Long) = out.durationUs(durationUs)

    override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int =
        out.sampleData(input, length, allowEndOfInput, sampleDataPart)

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) =
        out.sampleData(data, length, sampleDataPart)

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?,
    ) = out.sampleMetadata(timeUs, flags, size, offset, cryptoData)
}
