package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.Diag
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * What a job says about its finished file: the size, read once per answer, and the key two jobs on one file share.
 *
 * The key is a hash of the file's canonical path, so it is kept by path. A file that moves has a new path in its
 * record; one that goes, or whose size changes because something else now stands at that path, loses its key here.
 */
internal class FinishedFiles(
    private val sizeOf: (File) -> Long = File::length,
    private val keyOf: (String) -> String = JellyfinHolds::fileKeyOf,
) {
    class Look(val bytes: Long, val key: String)

    private val kept = ConcurrentHashMap<String, Look>()
    private val looks = AtomicInteger()
    private val hashed = AtomicInteger()

    fun look(path: String): Look {
        val count = looks.incrementAndGet()
        if (count % LOG_EVERY == 0) Diag.log("home", "🔑 file keys: $count looks, ${hashed.get()} hashed")
        val bytes = sizeOf(File(path))
        kept[path]?.takeIf { it.bytes == bytes }?.let { return it }
        hashed.incrementAndGet()
        val look = Look(bytes, keyOf(path))
        if (bytes > 0) kept[path] = look else kept.remove(path)
        return look
    }

    fun keepOnly(paths: Set<String>) {
        kept.keys.retainAll(paths)
    }

    private companion object {
        const val LOG_EVERY = 100_000
    }
}
