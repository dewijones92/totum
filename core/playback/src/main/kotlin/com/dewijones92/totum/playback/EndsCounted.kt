package com.dewijones92.totum.playback

internal class EndsCounted(private val now: () -> Long) {

    private class Counted(val id: String, val at: Long, val how: String)

    private var last: Counted? = null

    fun alreadyCounted(id: String, how: String): String? {
        val at = now()
        val before = last
        if (before != null && before.id == id && at - before.at < DUPLICATE_END_MS) {
            return "already counted ${at - before.at}ms ago (${before.how})"
        }
        last = Counted(id, at, how)
        return null
    }

    private companion object {
        const val DUPLICATE_END_MS = 3_000L
    }
}
