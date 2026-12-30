package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.OutsideProgram
import java.io.File

/**
 * How tall the picture of a file is, as people name it: the shorter side. An upright 1080 × 1920 video is 1080p, and
 * asks no more of a decoder than one that lies down.
 */
public class VideoHeightProbe(private val tools: MediaTools, private val limitMs: Long = LIMIT_MS) {

    public fun heightOf(file: File): Int? {
        val ffprobe = tools.ffprobe?.takeIf { it.exists() }
        if (ffprobe == null) {
            Diag.warn("download", "dewidebug no ffprobe, so the height of ${file.name} cannot be read")
            return null
        }
        val ended = OutsideProgram.run(
            listOf(
                ffprobe.absolutePath, "-v", "error", "-select_streams", "v:0",
                "-show_entries", "stream=width,height", "-of", "csv=p=0", file.absolutePath,
            ),
            limitMs,
            errorsInOutput = true,
        )
        val height = if (ended.succeeded) videoHeightFrom(ended.text) else null
        if (height == null) {
            Diag.log(
                "download",
                "dewidebug ffprobe found no video height in ${file.name} (${ended.how}): ${ended.text.take(LOG_CHARS)}",
            )
        }
        return height
    }

    private companion object {
        const val LIMIT_MS = 30_000L
        const val LOG_CHARS = 200
    }
}

public fun videoHeightFrom(ffprobeOutput: String): Int? =
    ffprobeOutput.lineSequence().firstNotNullOfOrNull { line ->
        val sides = line.trim().trimEnd(',').split(',').map { it.toIntOrNull() ?: 0 }
        sides.takeIf { it.size == SIDES }?.min()?.takeIf { it > 0 }
    }

private const val SIDES = 2
