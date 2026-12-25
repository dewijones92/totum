package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag

public class JobListTally(
    private val what: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val everyMs: Long = EVERY_MS,
) {
    private class Counts {
        var answers = 0L
        var whole = 0L
        var bytes = 0L
        var sent = 0L

        fun add(isWhole: Boolean, plain: Long, onTheWire: Long?) {
            answers++
            if (isWhole) whole++
            bytes += plain
            sent += onTheWire ?: 0
        }

        fun words(): String = "$answers answer(s), $whole with the whole list and ${answers - whole} with only " +
            "what changed, ${bytes / KB} KB of JSON" + if (sent > 0) " sent as ${sent / KB} KB" else ""
    }

    private val total = Counts()
    private var lately = Counts()
    private var latelyFromMs = clock()

    @Synchronized
    public fun count(whole: Boolean, bytes: Long, sentBytes: Long? = null) {
        total.add(whole, bytes, sentBytes)
        lately.add(whole, bytes, sentBytes)
        val now = clock()
        val forMs = now - latelyFromMs
        if (forMs in 0 until everyMs) return
        Diag.log("home", "dewidebug 📋 $what, last ${forMs / MS_PER_MINUTE} min: ${lately.words()}")
        lately = Counts()
        latelyFromMs = now
    }

    @Synchronized
    public fun words(): String = total.words()

    private companion object {
        const val EVERY_MS = 30 * 60_000L
        const val MS_PER_MINUTE = 60_000L
        const val KB = 1024L
    }
}
