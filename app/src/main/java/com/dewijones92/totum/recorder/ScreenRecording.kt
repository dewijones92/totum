package com.dewijones92.totum.recorder

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Handler
import android.view.WindowManager
import com.dewijones92.totum.common.Diag
import java.io.FileDescriptor

internal class ScreenRecording private constructor(
    private val projection: MediaProjection,
    private val recorder: MediaRecorder,
    private val display: VirtualDisplay,
    private val callback: MediaProjection.Callback,
    val size: CaptureSize,
) {
    fun finish(): Boolean {
        recorder.setOnInfoListener(null)
        recorder.setOnErrorListener(null)
        val wrote = runCatching { recorder.stop() }
            .onFailure { Diag.warn(TAG, "dewidebug recorder encoder stop failed; the file may be empty", it) }
            .isSuccess
        runCatching { recorder.release() }
        runCatching { display.release() }
        runCatching { projection.unregisterCallback(callback) }
        runCatching { projection.stop() }
        Diag.log(TAG, "dewidebug recorder capture released wroteVideo=$wrote")
        return wrote
    }

    companion object {
        private const val TAG = "recorder"
        private const val FRAME_RATE = 30
        private const val VIDEO_BITS_PER_SECOND = 8_000_000
        private const val AUDIO_BITS_PER_SECOND = 128_000
        private const val AUDIO_SAMPLE_RATE = 44_100

        @Suppress("LongParameterList", "TooGenericExceptionCaught")
        fun begin(
            context: Context,
            projection: MediaProjection,
            output: FileDescriptor,
            withMic: Boolean,
            mostBytes: Long?,
            handler: Handler,
            onProjectionStopped: () -> Unit,
            onStoppedItself: (StoppedItself, String) -> Unit,
        ): ScreenRecording {
            val callback = object : MediaProjection.Callback() {
                override fun onStop() {
                    Diag.log(TAG, "dewidebug recorder the system ended the screen capture")
                    onProjectionStopped()
                }
            }
            projection.registerCallback(callback, handler)
            val bounds = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            val size = captureSize(bounds.width(), bounds.height())
            val density = context.resources.displayMetrics.densityDpi
            val recorder = MediaRecorder(context)
            try {
                recorder.setUp(size, withMic, mostBytes)
                recorder.tellWhenItStopsItself(onStoppedItself)
                recorder.setOutputFile(output)
                recorder.prepare()
                val display = checkNotNull(
                    projection.createVirtualDisplay(
                        "totum-recorder",
                        size.width,
                        size.height,
                        density,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        recorder.surface,
                        null,
                        handler,
                    ),
                ) { "Android would not make a display to capture" }
                recorder.start()
                Diag.log(
                    TAG,
                    "dewidebug recorder encoder=H264 ${size.width}x${size.height} dpi=$density fps=$FRAME_RATE " +
                        "videoBitrate=$VIDEO_BITS_PER_SECOND mic=$withMic mostBytes=$mostBytes " +
                        "audio=${if (withMic) "AAC ${AUDIO_SAMPLE_RATE}Hz $AUDIO_BITS_PER_SECOND" else "none"} " +
                        "screen=${bounds.width()}x${bounds.height()}",
                )
                return ScreenRecording(projection, recorder, display, callback, size)
            } catch (failure: Exception) {
                runCatching { recorder.release() }
                runCatching { projection.unregisterCallback(callback) }
                throw failure
            }
        }

        private fun MediaRecorder.setUp(size: CaptureSize, withMic: Boolean, mostBytes: Long?) {
            if (withMic) setAudioSource(MediaRecorder.AudioSource.MIC)
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            setVideoSize(size.width, size.height)
            setVideoFrameRate(FRAME_RATE)
            setVideoEncodingBitRate(VIDEO_BITS_PER_SECOND)
            if (withMic) {
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(AUDIO_BITS_PER_SECOND)
                setAudioSamplingRate(AUDIO_SAMPLE_RATE)
            }
            if (mostBytes == null) return
            runCatching { setMaxFileSize(mostBytes) }.onFailure {
                Diag.warn(TAG, "dewidebug recorder the file could not be limited to $mostBytes bytes", it)
            }
        }

        private fun MediaRecorder.tellWhenItStopsItself(onStoppedItself: (StoppedItself, String) -> Unit) {
            setOnInfoListener { _, what, extra ->
                Diag.log(TAG, "dewidebug recorder encoder said info=$what extra=$extra")
                stoppedItselfAt(what)?.let { onStoppedItself(it, "the file is as big as the free space allows") }
            }
            setOnErrorListener { _, what, extra ->
                Diag.warn(TAG, "dewidebug recorder encoder error=$what extra=$extra")
                onStoppedItself(StoppedItself.COULD_NOT_GO_ON, "encoder error $what ($extra)")
            }
        }
    }
}
