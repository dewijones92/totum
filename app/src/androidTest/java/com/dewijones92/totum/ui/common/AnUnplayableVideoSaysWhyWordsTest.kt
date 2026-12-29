package com.dewijones92.totum.ui.common

import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.PlaybackProblem
import com.dewijones92.totum.playback.TrackKind
import com.dewijones92.totum.queue.RefusedTap
import org.junit.Assert.assertEquals
import org.junit.Test

class AnUnplayableVideoSaysWhyWordsTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun signedOutTheWayOutComesFirstAndTheTitleLast() {
        val tap = RefusedTap("21 Quill Street", null)

        assertEquals(
            "🔑 Sign in to play this: Library → Account. “21 Quill Street”",
            context.refusalMessage(tap, signedIn = false),
        )
        assertEquals(
            "❌ Couldn't play “21 Quill Street”: YouTube gave no stream for it",
            context.refusalMessage(tap, signedIn = true),
        )
    }

    @Test
    fun aVideoThePhoneCannotDecodeNamesItsCodec() {
        val tap = RefusedTap(
            "21 Quill Street",
            null,
            problem = PlaybackProblem.CannotDecode(TrackKind.VIDEO, "HEVC 10-bit", "ERROR_CODE_DECODING_FAILED"),
        )

        assertEquals(
            "❌ Couldn't play “21 Quill Street”: this phone can't play this video (HEVC 10-bit)",
            context.refusalMessage(tap, signedIn = true),
        )
    }

    @Test
    fun aSoundItCannotDecodeSaysSound() {
        val tap = RefusedTap(
            "Hoof",
            null,
            problem = PlaybackProblem.CannotDecode(TrackKind.AUDIO, "E-AC-3", "ERROR_CODE_DECODING_FAILED"),
        )

        assertEquals(
            "❌ Couldn't play “Hoof”: this phone can't play this sound (E-AC-3)",
            context.refusalMessage(tap, signedIn = true),
        )
    }

    @Test
    fun aDecoderThatStoppedOnASupportedFormatSaysSo() {
        val tap = RefusedTap(
            "Hoof",
            null,
            problem = PlaybackProblem.CannotDecode(
                TrackKind.AUDIO,
                "E-AC-3",
                "ERROR_CODE_DECODING_FAILED",
                formatSupported = true,
            ),
        )

        assertEquals(
            "❌ Couldn't play “Hoof”: this phone's E-AC-3 decoder stopped on this sound",
            context.refusalMessage(tap, signedIn = true),
        )
    }

    @Test
    fun aVideoWhoseSoundPlaysInsteadSaysThatAndWhy() {
        val tap = RefusedTap(
            "Hoof",
            null,
            problem = PlaybackProblem.CannotDecode(TrackKind.VIDEO, "HEVC 10-bit", "ERROR_CODE_DECODING_FAILED"),
            soundPlays = true,
        )

        assertEquals(
            "🎧 Only the sound plays: this phone can't play this video (HEVC 10-bit). “Hoof”",
            context.refusalMessage(tap, signedIn = true),
        )
    }

    @Test
    fun aPictureBeyondTheDeviceSaysWhatItReaches() {
        val tap = RefusedTap(
            "Hoof",
            null,
            problem = PlaybackProblem.CannotDecode(
                TrackKind.VIDEO,
                "VP9",
                "ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES",
                mimeType = "video/x-vnd.on2.vp9",
                width = 3840,
                height = 2160,
            ),
        )

        assertEquals(
            "❌ Couldn't play “Hoof”: VP9 at 3840×2160 is beyond this device, which reaches 1080p",
            context.refusalMessage(tap, signedIn = true, reach = { 1080 }),
        )
    }

    @Test
    fun aFilmPlayingWithoutSoundIsNotCalledUnplayable() {
        val tap = RefusedTap("Hoof", null, problem = PlaybackProblem.NoDecoderForSound("AC-4", instead = null))

        assertEquals(
            "🔇 “Hoof” plays without sound: no decoder for AC-4 on this phone",
            context.refusalMessage(tap, signedIn = true),
        )
    }

    @Test
    fun aFilmPlayingItsOtherSoundTrackSaysWhichAndWhy() {
        val tap = RefusedTap("Hoof", null, problem = PlaybackProblem.NoDecoderForSound("AC-4", instead = "AAC"))

        assertEquals(
            "🔇 No decoder for AC-4 on this phone, so “Hoof” plays its AAC sound track instead",
            context.refusalMessage(tap, signedIn = true),
        )
    }

    @Test
    fun anyOtherFailureNamesTheError() {
        val tap = RefusedTap("Hoof", null, problem = PlaybackProblem.Failed("ERROR_CODE_IO_FILE_NOT_FOUND"))

        assertEquals(
            "❌ Couldn't play “Hoof”: playback failed (ERROR_CODE_IO_FILE_NOT_FOUND)",
            context.refusalMessage(tap, signedIn = true),
        )
    }
}
