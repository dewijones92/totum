package com.dewijones92.totum.ytdlp

import com.dewijones92.totum.common.OutsideProgram
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

public object FfmpegMerge {

    public suspend fun merge(ffmpeg: String, video: File, audio: File, output: File): String? =
        withContext(Dispatchers.IO) {
            val ended = OutsideProgram.run(
                listOf(
                    ffmpeg, "-y", "-nostdin", "-loglevel", "error",
                    "-i", video.absolutePath, "-i", audio.absolutePath,
                    "-map", "0:v:0", "-map", "1:a:0", "-c", "copy", "-f", "matroska", output.absolutePath,
                ),
                TimeUnit.MINUTES.toMillis(MERGE_TIMEOUT_MINUTES),
                errorsInOutput = true,
            )
            when {
                ended.timedOut -> "ffmpeg did not finish in $MERGE_TIMEOUT_MINUTES min"
                !ended.succeeded -> "ffmpeg exited ${ended.exitCode}: ${ended.text.take(MERGE_LOG_CHARS)}"
                !output.exists() || output.length() == 0L -> "ffmpeg wrote nothing"
                else -> null
            }
        }

    private const val MERGE_TIMEOUT_MINUTES = 10L
    private const val MERGE_LOG_CHARS = 400
}
