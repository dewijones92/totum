package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.MediaItemId
import java.security.MessageDigest

internal const val MEDIA_SUFFIX = ".media"
internal const val UPGRADE_MARK = ".upgrade."
internal const val UPGRADE_SUFFIX = ".upgrade.media"
internal const val INCOMING_SUFFIX = ".incoming.part"
internal const val CAPTIONS_SUFFIX = ".captions"

/**
 * The one place a download's file name is made from its item id (ADR 226).
 *
 * New files are named from a SHA-256 of the id, so two ids can never share one. Files made before ADR 226
 * are named from `String.hashCode()`, which two different ids can share; those keep their name because
 * their record already holds the path, and [legacy] only exists so a leftover with no record can still be found.
 */
internal object DownloadFileNames {
    private const val DIGEST_BYTES = 16
    private const val HEX = "0123456789abcdef"
    private const val BYTE_MASK = 0xFF
    private const val NIBBLE_MASK = 0x0F
    private const val NIBBLE_BITS = 4

    fun current(id: MediaItemId): String = digest(id) + MEDIA_SUFFIX

    fun currentUpgrade(id: MediaItemId): String = digest(id) + UPGRADE_SUFFIX

    /** [upload] is this sending's own name: a resend can begin while the sending that broke is still open. */
    fun currentIncoming(id: MediaItemId, upload: String): String = "${digest(id)}.$upload$INCOMING_SUFFIX"

    fun currentCaptions(id: MediaItemId): String = digest(id) + CAPTIONS_SUFFIX

    fun legacy(id: MediaItemId): String = id.value.hashCode().toUInt().toString() + MEDIA_SUFFIX

    fun legacyUpgrade(id: MediaItemId): String = id.value.hashCode().toUInt().toString() + UPGRADE_SUFFIX

    private fun digest(id: MediaItemId): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(id.value.toByteArray(Charsets.UTF_8))
        return buildString(DIGEST_BYTES * 2) {
            bytes.take(DIGEST_BYTES).forEach {
                val value = it.toInt() and BYTE_MASK
                append(HEX[value shr NIBBLE_BITS]).append(HEX[value and NIBBLE_MASK])
            }
        }
    }
}
