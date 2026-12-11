package com.dewijones92.totum.data.transcript

public fun List<Cue>.toWebVtt(): String {
    val cues = this
    return buildString {
        append("WEBVTT\n\n")
        cues.forEach { cue ->
            append(stamp(cue.startMs)).append(" --> ").append(stamp(cue.endMs)).append('\n')
            append(cue.text).append("\n\n")
        }
    }
}

private fun stamp(ms: Long): String {
    val total = ms.coerceAtLeast(0)
    val hours = total / MS_PER_HOUR
    val minutes = total / MS_PER_MINUTE % MINUTES_PER_HOUR
    val seconds = total / MS_PER_SECOND % SECONDS_PER_MINUTE
    return "%02d:%02d:%02d.%03d".format(hours, minutes, seconds, total % MS_PER_SECOND)
}

private const val SECONDS_PER_MINUTE = 60
private const val MINUTES_PER_HOUR = 60
private const val MS_PER_SECOND = 1_000L
private const val MS_PER_MINUTE = 60_000L
private const val MS_PER_HOUR = 3_600_000L
