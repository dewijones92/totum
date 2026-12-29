package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.KaraokeHidden
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.SegmentKeep
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal class SegmentCache(
    private val root: File,
    private val capBytes: Long = DEFAULT_CAP_BYTES,
    private val keepFreeBytes: Long = DEFAULT_KEEP_FREE_BYTES,
    private val freeBytes: () -> Long = { root.apply { mkdirs() }.usableSpace },
) {
    private val used = AtomicLong()
    private val opened = AtomicInteger()

    init {
        sweep()
    }

    val usedBytes: Long get() = used.get()

    fun open(label: String): SegmentKeep {
        val name = KaraokeHidden.hide(label).replace(UNSAFE, "_").takeLast(MAX_NAME)
        val dir = File(root, "${opened.incrementAndGet()}-$name")
        Diag.log(
            "cast",
            "dewidebug audio cache: opened $label at ${dir.path} [cache holds ${used.get()} of $capBytes bytes, " +
                "disk keeps $keepFreeBytes bytes free]",
        )
        return DiskKeep(label, dir)
    }

    private fun sweep() {
        val left = root.listFiles { file -> file.isDirectory && LEFTOVER.matches(file.name) }.orEmpty()
        left.forEach { it.deleteRecursively() }
        if (left.isNotEmpty()) {
            Diag.log("cast", "dewidebug audio cache: removed ${left.size} leftover folder(s) from an earlier run")
        }
    }

    private inner class DiskKeep(private val label: String, private val dir: File) : SegmentKeep {
        private val mine = AtomicLong()
        private val sizes = java.util.concurrent.ConcurrentHashMap<Int, Long>()

        override fun read(segment: Int): ByteArray? =
            runCatching { File(dir, "$segment.m4s").readBytes() }
                .onFailure { Diag.warn("cast", "dewidebug audio cache $label: segment $segment unreadable", it) }
                .getOrNull()

        override fun write(segment: Int, bytes: ByteArray): Boolean {
            val size = bytes.size.toLong()
            if (used.get() + size > capBytes) {
                Diag.log(
                    "cast",
                    "dewidebug audio cache $label: full at ${used.get()} of $capBytes bytes, refusing $segment"
                )
                return false
            }
            val free = freeBytes()
            if (free - size < keepFreeBytes) {
                Diag.log(
                    "cast",
                    "dewidebug audio cache $label: the disk has $free bytes free, below the $keepFreeBytes kept " +
                        "free, refusing $segment",
                )
                return false
            }
            return try {
                dir.mkdirs()
                val tmp = File(dir, "$segment.part")
                tmp.writeBytes(bytes)
                Files.move(tmp.toPath(), File(dir, "$segment.m4s").toPath(), StandardCopyOption.ATOMIC_MOVE)
                val replaced = sizes.put(segment, size) ?: 0L
                mine.addAndGet(size - replaced)
                used.addAndGet(size - replaced)
                true
            } catch (e: IOException) {
                Diag.warn("cast", "dewidebug audio cache $label: could not write segment $segment", e)
                false
            }
        }

        override fun release() {
            val gave = mine.getAndSet(0)
            used.addAndGet(-gave)
            val removed = dir.deleteRecursively()
            Diag.log(
                "cast",
                "dewidebug audio cache $label: released ${sizes.size} segment(s), $gave bytes, " +
                    "folder removed=$removed [cache now holds ${used.get()} bytes]",
            )
            sizes.clear()
        }
    }

    internal companion object {
        const val DEFAULT_CAP_BYTES = 1024L * 1024 * 1024
        const val DEFAULT_KEEP_FREE_BYTES = 2048L * 1024 * 1024
        private const val MAX_NAME = 60
        private val UNSAFE = Regex("[^A-Za-z0-9._-]")
        private val LEFTOVER = Regex("\\d+-.*")

        fun fromEnv(root: File): SegmentCache? {
            val capMb = System.getenv("TOTUM_AUDIO_CACHE_MB")?.toLongOrNull()
            if (capMb != null && capMb <= 0) {
                Diag.log("cast", "dewidebug audio cache: switched off by TOTUM_AUDIO_CACHE_MB=$capMb")
                return null
            }
            val freeMb = System.getenv("TOTUM_AUDIO_CACHE_FREE_MB")?.toLongOrNull()
            return SegmentCache(
                root,
                capMb?.let { it * MB } ?: DEFAULT_CAP_BYTES,
                freeMb?.let { it * MB } ?: DEFAULT_KEEP_FREE_BYTES,
            )
        }

        private const val MB = 1024L * 1024
    }
}
