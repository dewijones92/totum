package com.dewijones92.totum.data.pictures

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

public data class SavedPicture(val file: File, val sameLink: Boolean)

public data class PictureUsage(val count: Int, val bytes: Long)

public class SavedPictures(private val dir: File, public val maxBytes: Long = MAX_BYTES) {

    private class Kept(val file: File, val linkHash: String, val bytes: Long)

    private val kept: ConcurrentHashMap<PictureKey, Kept> by lazy { readDirectory() }
    private val used = MutableStateFlow(PictureUsage(0, 0))

    public val usage: StateFlow<PictureUsage> = used.asStateFlow()

    public val hasRoom: Boolean get() = used.value.bytes < maxBytes

    public fun load(): PictureUsage {
        publish()
        return used.value
    }

    public fun find(url: String): SavedPicture? = find(PictureLink(url))

    public fun find(link: PictureLink): SavedPicture? {
        val entry = kept[link.key] ?: return null
        if (!entry.file.exists()) {
            kept.remove(link.key, entry)
            publish()
            return null
        }
        return SavedPicture(entry.file, sameLink = entry.linkHash == link.linkHash)
    }

    public operator fun contains(key: PictureKey): Boolean = kept.containsKey(key)

    public fun keys(): Set<PictureKey> = kept.keys.toSet()

    @Synchronized
    public fun save(link: PictureLink, bytes: ByteArray): Boolean {
        val before = kept[link.key]
        val others = kept.values.sumOf { it.bytes } - (before?.bytes ?: 0L)
        if (others >= maxBytes) return false
        val target = File(dir, "${link.key.value}-${link.linkHash}$SUFFIX")
        val part = File(dir, "${target.name}$PART")
        try {
            dir.mkdirs()
            part.writeBytes(bytes)
            if (!part.renameTo(target)) throw IOException("a finished picture could not be moved into place")
        } catch (failure: IOException) {
            part.delete()
            Diag.warn(TAG, "dewidebug saved pictures: a picture could not be written", failure)
            return false
        }
        kept[link.key] = Kept(target, link.linkHash, bytes.size.toLong())
        if (before != null && before.file != target) before.file.delete()
        publish()
        return true
    }

    @Synchronized
    public fun remove(keys: Collection<PictureKey>): Int {
        val gone = keys.count { key -> kept.remove(key)?.also { it.file.delete() } != null }
        if (gone > 0) publish()
        return gone
    }

    private fun publish() {
        val entries = kept.values.toList()
        used.value = PictureUsage(entries.size, entries.sumOf { it.bytes })
    }

    private fun readDirectory(): ConcurrentHashMap<PictureKey, Kept> {
        val found = ConcurrentHashMap<PictureKey, Kept>()
        dir.listFiles().orEmpty().forEach { file ->
            if (file.name.endsWith(PART)) {
                file.delete()
                return@forEach
            }
            val (key, link) = FILE_NAME.matchEntire(file.name)?.destructured ?: return@forEach
            found.put(PictureKey(key), Kept(file, link, file.length()))?.file?.delete()
        }
        return found
    }

    public companion object {
        public const val MAX_BYTES: Long = 150L * 1024 * 1024
        private const val TAG = "download"
        private const val SUFFIX = ".picture"
        private const val PART = ".part"
        private val FILE_NAME =
            Regex("([0-9a-f]{${PictureLink.KEY_CHARS}})-([0-9a-f]{${PictureLink.LINK_CHARS}})\\.picture")
    }
}
