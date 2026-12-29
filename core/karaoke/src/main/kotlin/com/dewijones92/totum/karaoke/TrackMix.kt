package com.dewijones92.totum.karaoke

/** How loud each part of a song is, from 0 to 1, where 1 is as the page made it. */
public data class TrackVolumes(public val voice: Float, public val piano: Float, public val guide: Float) {
    public companion object {
        /** What the page itself starts with. */
        public val AS_ON_THE_PAGE: TrackVolumes = TrackVolumes(voice = 1f, piano = 1f, guide = 0.5f)
    }
}

/**
 * Four channels to two, with a volume for each part (ADR 322). A volume glides to its new value, because a step in
 * the sound is heard as a click.
 */
public class TrackMix(sampleRate: Int, start: TrackVolumes) {
    private val step = 1f / (sampleRate * GLIDE_SECONDS)
    private var voice = start.voice
    private var piano = start.piano
    private var guide = start.guide

    /** Mixes [frames] frames of [FourTracks] into left and right. */
    public fun mix(input: ShortArray, frames: Int, wanted: TrackVolumes, output: ShortArray) {
        for (frame in 0 until frames) {
            voice = voice.towards(wanted.voice)
            piano = piano.towards(wanted.piano)
            guide = guide.towards(wanted.guide)
            val at = frame * FourTracks.CHANNELS
            val middle = input[at + FourTracks.VOICE] * voice + input[at + FourTracks.GUIDE] * guide
            output[2 * frame] = sample(middle + input[at + FourTracks.PIANO_LEFT] * piano)
            output[2 * frame + 1] = sample(middle + input[at + FourTracks.PIANO_RIGHT] * piano)
        }
    }

    private fun Float.towards(wanted: Float): Float =
        if (this < wanted) minOf(this + step, wanted) else maxOf(this - step, wanted)

    private fun sample(value: Float): Short =
        Math.round(value).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    private companion object {
        const val GLIDE_SECONDS = 0.05f
    }
}
