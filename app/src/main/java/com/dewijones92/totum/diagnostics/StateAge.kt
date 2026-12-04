package com.dewijones92.totum.diagnostics

internal object StateAge {
    private const val MS_PER_MINUTE = 60_000L
    private const val MINUTES_PER_HOUR = 60L

    fun words(ageMs: Long): String {
        val minutes = (ageMs / MS_PER_MINUTE).coerceAtLeast(0)
        val hours = minutes / MINUTES_PER_HOUR
        val rest = minutes % MINUTES_PER_HOUR
        val span = when {
            minutes == 0L -> return "state captured just now"
            hours == 0L -> "$rest min"
            rest == 0L -> "$hours h"
            else -> "$hours h $rest min"
        }
        return "state captured $span before it was sent"
    }
}
