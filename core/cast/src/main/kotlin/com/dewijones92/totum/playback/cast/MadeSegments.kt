package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.util.BitSet

internal class MadeSegments(private val name: String, private val keep: SegmentKeep?) {
    private val window = HashMap<Int, ByteArray>()
    private val kept = BitSet()
    private var full = false

    val keeping: Boolean get() = keep != null && !full

    val keptCount: Int get() = kept.cardinality()

    val state: String get() = if (keep == null) "none" else if (full) "full" else "on"

    fun isKept(segment: Int): Boolean = keep != null && kept.get(segment)

    fun nextToMake(from: Int, lastReal: Int, total: Int): Int? {
        val next = kept.nextClearBit(0)
        return if (next == from || next > lastReal || next >= total) null else next
    }

    fun get(segment: Int): ByteArray? {
        window[segment]?.let { return it }
        val store = keep ?: return null
        if (!kept.get(segment)) return null
        val bytes = store.read(segment)
        if (bytes == null) {
            kept.clear(segment)
            Diag.warn(
                "cast",
                "dewidebug $name: segment $segment was kept but could not be read back; making it again",
            )
        }
        return bytes
    }

    fun put(segment: Int, bytes: ByteArray) {
        val store = keep
        if (store != null && !full) {
            if (store.write(segment, bytes)) {
                kept.set(segment)
                return
            }
            full = true
            Diag.warn(
                "cast",
                "dewidebug $name: the keep refused segment $segment ($keptCount kept); " +
                    "going back to a short window made on demand",
            )
        }
        window[segment] = bytes
    }

    fun forgetAll() {
        window.clear()
        kept.clear()
    }

    fun retainWindow(wanted: (Int) -> Boolean) {
        window.keys.retainAll(wanted)
    }

    fun release() {
        keep?.release()
    }
}
