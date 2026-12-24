package com.dewijones92.totum.recorder

import android.media.MediaRecorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class RecorderPureRulesTest {

    @Test
    fun `a tall phone screen is scaled so its long side is at most 1920 and keeps its shape`() {
        assertEquals(CaptureSize(864, 1920), captureSize(1080, 2400))
        assertEquals(CaptureSize(886, 1920), captureSize(1440, 3120))
    }

    @Test
    fun `landscape is scaled the same way round`() {
        assertEquals(CaptureSize(1920, 864), captureSize(2400, 1080))
    }

    @Test
    fun `a screen already within the cap is recorded at its own size`() {
        assertEquals(CaptureSize(1080, 1920), captureSize(1080, 1920))
        assertEquals(CaptureSize(720, 1280), captureSize(720, 1280))
        assertEquals(CaptureSize(1920, 1080), captureSize(1920, 1080))
    }

    @Test
    fun `an odd screen size is made even because the encoder wants it`() {
        assertEquals(CaptureSize(1080, 1920), captureSize(1081, 1921))
        val odd = captureSize(721, 1281)
        assertEquals(0, odd.width % 2)
        assertEquals(0, odd.height % 2)
    }

    @Test
    fun `a tiny screen never becomes smaller than two pixels each way`() {
        assertEquals(CaptureSize(2, 2), captureSize(1, 1))
        assertEquals(CaptureSize(2, 50), captureSize(1, 50))
    }

    @Test
    fun `a different cap is honoured`() {
        assertEquals(CaptureSize(540, 960), captureSize(1080, 1920, longSideCap = 960))
    }

    @Test
    fun `whatever the screen the result is even, within the cap and within one percent of the shape`() {
        listOf(
            1080 to 2340, 1080 to 2400, 1440 to 3088, 1344 to 2992, 800 to 1280, 2560 to 1600, 3840 to 2160,
            1812 to 2176, 1264 to 2780,
        ).forEach { (w, h) ->
            val size = captureSize(w, h)
            assertEquals("$w x $h width even", 0, size.width % 2)
            assertEquals("$w x $h height even", 0, size.height % 2)
            assertTrue("$w x $h long side", maxOf(size.width, size.height) <= 1920)
            val shape = w.toDouble() / h
            val got = size.width.toDouble() / size.height
            assertTrue("$w x $h shape $shape vs $got", kotlin.math.abs(shape - got) / shape < 0.01)
        }
    }

    private fun named(vararg parts: String) = "Totum-" + parts.joinToString("-") + ".mp4"

    @Test
    fun `a recording is named after the moment it started, to the second`() {
        assertEquals(
            named("2026", "11", "07", "04", "10", "05"),
            recordingName(LocalDateTime.of(2026, 11, 7, 4, 10, 5))
        )
        assertEquals(named("2026", "01", "02", "03", "04", "05"), recordingName(LocalDateTime.of(2026, 1, 2, 3, 4, 5)))
        assertNotEquals(
            recordingName(LocalDateTime.of(2026, 11, 7, 4, 10, 5)),
            recordingName(LocalDateTime.of(2026, 11, 7, 4, 10, 6)),
        )
    }

    @Test
    fun `an unfinished recording that is empty is deleted`() {
        assertEquals(OrphanVerdict.Delete("the file is empty"), orphanVerdict(0, 5_000))
        assertEquals(OrphanVerdict.Delete("the file is empty"), orphanVerdict(-1, null))
    }

    @Test
    fun `one with bytes but nothing playable in them is deleted`() {
        assertTrue(orphanVerdict(4_096, null) is OrphanVerdict.Delete)
        assertTrue(orphanVerdict(4_096, 0) is OrphanVerdict.Delete)
        assertTrue(orphanVerdict(4_096, -5) is OrphanVerdict.Delete)
        assertEquals(
            "4096 bytes but no playable video in them",
            (orphanVerdict(4_096, null) as OrphanVerdict.Delete).why,
        )
    }

    @Test
    fun `one with a playable length is published into the gallery`() {
        assertEquals(OrphanVerdict.Publish, orphanVerdict(1_000_000, 10_000))
        assertEquals(OrphanVerdict.Publish, orphanVerdict(1, 1))
    }

    @Test
    fun `a recording whose encoder did not stop well is kept when it can be played`() {
        assertEquals(RecordingResult.Saved(4_096), recordingResult(false, 4_096, playableMs = 9_000, tookMs = 600_000))
        assertEquals(RecordingResult.Saved(4_096), recordingResult(true, 4_096, playableMs = null, tookMs = 600_000))
    }

    @Test
    fun `ten minutes that could not be kept are called lost, never too short`() {
        assertEquals(
            RecordingResult.Lost("4096 bytes but no playable video in them"),
            recordingResult(false, 4_096, playableMs = null, tookMs = 600_000),
        )
        assertEquals(
            RecordingResult.Lost("the file is empty"),
            recordingResult(true, 0, playableMs = null, tookMs = 600_000),
        )
    }

    @Test
    fun `a stop straight after the start is still called too short`() {
        assertEquals(RecordingResult.TooShort, recordingResult(false, 0, playableMs = null, tookMs = 300))
    }

    @Test
    fun `a recording leaves room on the phone, and a nearly full one still gets a little`() {
        val mb = 1024L * 1024
        assertEquals(200 * mb, leftFreeFrom(1_000 * mb))
        assertEquals(140 * mb, leftFreeFrom(150 * mb))
        assertEquals(0L, leftFreeFrom(5 * mb))
    }

    @Test
    fun `whatever fills the phone, the recording stops when the room to leave free is reached`() {
        assertEquals(false, isOutOfRoom(freeNow = 201, leftFree = 200))
        assertEquals(true, isOutOfRoom(freeNow = 200, leftFree = 200))
        assertEquals("a size Android will not tell stops nothing", false, isOutOfRoom(freeNow = null, leftFree = 200))
        assertEquals(false, isOutOfRoom(freeNow = 5, leftFree = null))
    }

    @Test
    fun `one that stopped by itself straight away is lost, not too short`() {
        assertEquals(
            RecordingResult.Lost("the file is empty"),
            recordingResult(false, 0, playableMs = null, tookMs = 1_000, StoppedItself.COULD_NOT_GO_ON),
        )
    }

    @Test
    fun `only the size limit means the encoder stopped itself, other notes from it do not`() {
        assertEquals(
            StoppedItself.COULD_NOT_GO_ON,
            stoppedItselfAt(MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED),
        )
        assertNull(stoppedItselfAt(MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_APPROACHING))
        assertNull(stoppedItselfAt(MediaRecorder.MEDIA_RECORDER_INFO_UNKNOWN))
    }

    @Test
    fun `what was switched off stays off on a phone that allows everything`() {
        val quiet = RecorderChoices(mic = false, face = false, taps = false)
        assertEquals(UsableChoices(quiet, emptyList()), quiet.usable(microphone = true, camera = true, overlay = true))
        assertEquals(
            UsableChoices(quiet, emptyList()),
            quiet.usable(microphone = false, camera = false, overlay = false),
        )
    }

    @Test
    fun `what the phone does not allow is left out and named once`() {
        val all = RecorderChoices()
        assertEquals(UsableChoices(all, emptyList()), all.usable(microphone = true, camera = true, overlay = true))
        assertEquals(
            UsableChoices(
                RecorderChoices(mic = false, face = false),
                listOf(RecorderMissing.MICROPHONE, RecorderMissing.CAMERA),
            ),
            all.usable(microphone = false, camera = false, overlay = false),
        )
        assertEquals(
            UsableChoices(RecorderChoices(face = false), listOf(RecorderMissing.OVERLAY)),
            all.usable(microphone = true, camera = true, overlay = false),
        )
    }

    @Test
    fun `a face bubble that cannot be shown gives a reason, never throws and leaves no window behind`() {
        var hidden = 0
        val hide: () -> Unit = { hidden++ }
        assertNull(whyNoFace({ true }, hide))
        assertEquals("this phone has no front camera", whyNoFace({ false }, hide))
        assertEquals(0, hidden)
        assertEquals("the camera could not be opened", whyNoFace({ error("camera service gone") }, hide))
        assertEquals(1, hidden)
    }
}
