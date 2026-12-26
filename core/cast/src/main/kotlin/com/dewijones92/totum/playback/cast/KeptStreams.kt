package com.dewijones92.totum.playback.cast

internal class KeptStreams(private val most: Int = MOST) {
    private val leastRecentFirst = LinkedHashSet<String>()
    private val lastAskedFor = LinkedHashSet<String>()

    @Synchronized
    fun opened(token: String): List<String> {
        leastRecentFirst.add(token)
        val leaving = leastRecentFirst.filter { it != token && it !in lastAskedFor }
            .take((leastRecentFirst.size - most).coerceAtLeast(0))
        leastRecentFirst.removeAll(leaving.toSet())
        return leaving
    }

    @Synchronized
    fun askedFor(token: String) {
        if (token.isNotEmpty()) return
        if (!leastRecentFirst.remove(token)) return
        leastRecentFirst.add(token)
        lastAskedFor.remove(token)
        lastAskedFor.add(token)
        if (lastAskedFor.size > PLAYING_AND_NEXT) lastAskedFor.remove(lastAskedFor.first())
    }

    @Synchronized
    fun gone(token: String) {
        leastRecentFirst.remove(token)
        lastAskedFor.remove(token)
    }

    @Synchronized
    fun clear() {
        leastRecentFirst.clear()
        lastAskedFor.clear()
    }

    private companion object {
        const val MOST = 6
        const val PLAYING_AND_NEXT = 2
    }
}
