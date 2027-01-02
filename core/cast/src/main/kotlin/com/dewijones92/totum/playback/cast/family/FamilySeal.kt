package com.dewijones92.totum.playback.cast.family

import com.dewijones92.totum.playback.cast.tv.OneUseNumbers
import com.dewijones92.totum.playback.cast.tv.SealedFor
import com.dewijones92.totum.playback.cast.tv.SealedTo
import com.dewijones92.totum.playback.cast.tv.TvPairing
import com.dewijones92.totum.playback.cast.tv.TvSeal
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.io.encoding.Base64

/** What a phone and the device it controls say to each other. Whoever passes it on can neither read nor change it. */
public class FamilySeal(private val secret: String) {
    public enum class Of(internal val to: SealedTo, internal val purpose: SealedFor) {
        ORDER(SealedTo.THE_TV, SealedFor.FAMILY_ORDER),
        ANSWER(SealedTo.THE_PHONE, SealedFor.FAMILY_ANSWER),
        STATE(SealedTo.THE_PHONE, SealedFor.FAMILY_STATE),
    }

    /** In as many parts as its length needs. Each part knows its place, so none can be left out, added or moved. */
    public fun seal(what: Of, once: String, text: String): List<String> {
        val seal = TvSeal(secret, what.to, what.purpose)
        val zip = zipped(text)
        val parts = (zip.indices step PART_BYTES).map { zip.copyOfRange(it, minOf(it + PART_BYTES, zip.size)) }
        return parts.mapIndexed { index, part -> Base64.encode(seal.sealed(placed(once, index, parts.size), part)) }
    }

    /** Null when it was not sealed with this secret, for this use and with this number. */
    public fun open(what: Of, once: String, parts: List<String>): String? {
        if (parts.isEmpty() || parts.size > MOST_PARTS) return null
        val seal = TvSeal(secret, what.to, what.purpose)
        return try {
            val zip = ByteArrayOutputStream()
            parts.forEachIndexed { index, part ->
                zip.write(seal.opened(placed(once, index, parts.size), Base64.decode(part)) ?: return null)
            }
            unzipped(zip.toByteArray())
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun toString(): String = "FamilySeal"

    private fun placed(once: String, index: Int, of: Int) = "$once:$index:$of"

    private fun zipped(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray()) }
        return out.toByteArray()
    }

    private fun unzipped(bytes: ByteArray): String {
        val text = GZIPInputStream(bytes.inputStream()).use { it.readNBytes(MOST_TEXT_BYTES + 1) }
        if (text.size > MOST_TEXT_BYTES) throw IOException("over $MOST_TEXT_BYTES bytes of text")
        return text.toString(Charsets.UTF_8)
    }

    internal companion object {
        const val PART_BYTES = 100_000
        const val MOST_PARTS = 64
        const val MOST_TEXT_BYTES = 16 * 1024 * 1024
    }
}

/** Numbers that are good once and for half a minute, by the clock of the device that gives them. */
public class FamilyNumbers(private val clock: () -> Long = System::currentTimeMillis) {
    private val given = OneUseNumbers(clock)
    private var open: String? = null
    private var openedAtMs = 0L

    /** The same one until it is used or getting old, so that asking often pushes nobody's number out. */
    @Synchronized
    public fun current(): String {
        open?.takeIf { clock() - openedAtMs in 0 until RENEWED_AFTER_MS }?.let { return it }
        openedAtMs = clock()
        return given.give().also { open = it }
    }

    @Synchronized
    public fun use(once: String): Boolean {
        val good = given.use(once)
        if (good && once == open) open = null
        return good
    }

    public companion object {
        public const val LAST_MS: Long = OneUseNumbers.LASTS_MS
        private const val RENEWED_AFTER_MS = LAST_MS / 3

        /** For what is told unasked: nobody gave a number for it. */
        public fun unasked(): String = TvPairing.randomId()
    }
}
