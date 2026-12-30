package com.dewijones92.totum.playback.cast.tv

internal class OneUseNumbers(private val clock: () -> Long) {
    private val given = LinkedHashMap<String, Long>()

    @Synchronized
    fun give(): String {
        forgetOld()
        while (given.size >= MOST_GIVEN) given.remove(given.keys.first())
        return TvPairing.randomId().also { given[it] = clock() }
    }

    @Synchronized
    fun use(once: String): Boolean {
        forgetOld()
        return given.remove(once) != null
    }

    private fun forgetOld() {
        val now = clock()
        given.entries.removeAll { now - it.value >= LASTS_MS }
    }

    companion object {
        private const val MOST_GIVEN = 32
        const val LASTS_MS = 30_000L
    }
}
