package com.dewijones92.totum.extractors

import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder

/**
 * Media3 1.11.1 gives the last picture of an MPEG-2 film (`.mpg`, `.ts`) each time it is read at its end. A player
 * reads there once, but `MediaExtractorCompat` for every question it is asked, so the film never ended. Here it is read
 * once. By its source, Media3 1.12 needs none of this: `AnMpeg2FilmEndsOnceTest` turns red then, and says so.
 */
@UnstableApi
internal class StaysAtItsEnd(inner: Extractor) : DelegatingExtractor(inner) {
    private var isAtItsEnd = false

    override fun init(output: ExtractorOutput) {
        isAtItsEnd = false
        super.init(output)
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        if (isAtItsEnd) return Extractor.RESULT_END_OF_INPUT
        return super.read(input, seekPosition).also { isAtItsEnd = it == Extractor.RESULT_END_OF_INPUT }
    }

    override fun seek(position: Long, timeUs: Long) {
        isAtItsEnd = false
        super.seek(position, timeUs)
    }
}
