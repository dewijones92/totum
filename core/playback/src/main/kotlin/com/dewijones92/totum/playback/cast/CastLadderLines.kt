package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.VideoRung

internal object CastLadderLines {

    private const val FIELDS = 4
    private const val FIELDS_BEFORE_FRAME_RATE = 3
    private const val HEIGHT_AT = 0
    private const val CODEC_AT = 1
    private const val FPS_AT = 2
    private const val URL_AT = 3

    fun encode(rung: VideoRung): String =
        "${rung.height}\t${rung.codec.orEmpty()}\t${rung.fps?.toString().orEmpty()}\t${rung.url.value}"

    fun decode(line: String): CastRung? {
        val parts = line.split('\t', limit = FIELDS)
        val fields = when (parts.size) {
            FIELDS -> parts
            FIELDS_BEFORE_FRAME_RATE -> listOf(parts[0], parts[1], "", parts[2])
            else -> return null
        }
        return fields[HEIGHT_AT].toIntOrNull()?.let {
            CastRung(fields[URL_AT], it, fields[CODEC_AT].ifEmpty { null }, fields[FPS_AT].toIntOrNull())
        }
    }
}
