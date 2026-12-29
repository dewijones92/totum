package com.dewijones92.totum.extractors

import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SniffFailure
import androidx.media3.extractor.TrackOutput

@UnstableApi
internal abstract class DelegatingExtractor(protected val inner: Extractor) : Extractor {
    override fun sniff(input: ExtractorInput): Boolean = inner.sniff(input)

    override fun getSniffFailureDetails(): List<SniffFailure> = inner.sniffFailureDetails

    override fun init(output: ExtractorOutput) = inner.init(output)

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = inner.read(input, seekPosition)

    override fun seek(position: Long, timeUs: Long) = inner.seek(position, timeUs)

    override fun release() = inner.release()

    override fun getUnderlyingImplementation(): Extractor = inner.underlyingImplementation
}

@UnstableApi
internal open class ForwardingExtractorOutput(private val output: ExtractorOutput) : ExtractorOutput {
    override fun track(id: Int, type: Int): TrackOutput = output.track(id, type)

    override fun endTracks() = output.endTracks()

    override fun seekMap(seekMap: SeekMap) = output.seekMap(seekMap)
}
