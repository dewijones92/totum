package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * How tall the picture of a file is, as people name it: the shorter side. An upright 1080 × 1920 video is 1080p, and
 * asks no more of a decoder than one that lies down.
 */
public class VideoHeightProbe(private val tools: MediaTools) {

    public fun heightOf(file: File): Int? {
        val ffprobe = tools.ffprobe?.takeIf { it.exists() }
        if (ffprobe == null) {
            Diag.warn("download", "dewidebug no ffprobe, so the height of ${file.name} cannot be read")
            return null
        }
        val output = StringBuilder()
        val process = ProcessBuilder(
            ffprobe.absolutePath, "-v", "error", "-select_streams", "v:0",
            "-show_entries", "stream=width,height", "-of", "csv=p=0", file.absolutePath,
        ).redirectErrorStream(true).start()
        val reader = Thread { process.inputStream.bufferedReader().useLines { it.forEach(output::appendLine) } }
        reader.start()
        val finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) process.destroyForcibly()
        reader.join()
        val height = if (finished && process.exitValue() == 0) videoHeightFrom(output.toString()) else null
        if (height == null) {
            val why = if (!finished) "timed out after ${TIMEOUT_SECONDS}s" else "exit=${process.exitValue()}"
            Diag.log(
                "download",
                "dewidebug ffprobe found no video height in ${file.name} ($why): ${output.take(LOG_CHARS)}",
            )
        }
        return height
    }

    private companion object {
        const val TIMEOUT_SECONDS = 30L
        const val LOG_CHARS = 200
    }
}

public fun videoHeightFrom(ffprobeOutput: String): Int? =
    ffprobeOutput.lineSequence().firstNotNullOfOrNull { line ->
        val sides = line.trim().trimEnd(',').split(',').map { it.toIntOrNull() ?: 0 }
        sides.takeIf { it.size == SIDES }?.min()?.takeIf { it > 0 }
    }

private const val SIDES = 2
