package com.dewijones92.totum.domain

import java.security.MessageDigest

public object HomeFileIds {
    public const val SOURCE_NAME: String = "home-file"
    public const val PREFIX: String = "$SOURCE_NAME:"
    public val SOURCE: SourceId = SourceId(SOURCE_NAME)

    private const val DIGEST_BYTES = 8

    public fun id(kind: PhoneMediaKind, phonePath: String): MediaItemId =
        MediaItemId("$PREFIX${kind.key}:${digestOf(phonePath)}")

    public fun kindOf(id: String): PhoneMediaKind? {
        if (!id.startsWith(PREFIX)) return null
        val rest = id.removePrefix(PREFIX)
        return listOf(PhoneMediaKind.AUDIO, PhoneMediaKind.VIDEO).firstOrNull { rest.startsWith("${it.key}:") }
    }

    private fun digestOf(path: String): String =
        MessageDigest.getInstance("SHA-256").digest(path.toByteArray(Charsets.UTF_8))
            .take(DIGEST_BYTES).joinToString("") { "%02x".format(it) }
}

/** The id the Pi keeps this item under: its own, except for a file of the phone's, which the Pi files by its path. */
public val MediaItemId.idOnThePi: MediaItemId
    get() {
        val (kind, key) = PhoneMediaIds.parse(value) ?: return this
        val path = PhoneMediaIds.pathOf(key) ?: return this
        return if (kind == PhoneMediaKind.PHOTO) this else HomeFileIds.id(kind, path)
    }

public data class PhoneFileForThePi(public val playable: PlayableItem, public val phonePath: String) {
    public val audioOnly: Boolean get() = HomeFileIds.kindOf(playable.item.id.value) == PhoneMediaKind.AUDIO
}

public fun PlayableItem.phoneFileForThePi(): PhoneFileForThePi? {
    val (kind, key) = PhoneMediaIds.parse(item.id.value) ?: return null
    if (kind == PhoneMediaKind.PHOTO) return null
    val path = PhoneMediaIds.pathOf(key) ?: return null
    val forThePi = MediaItem(
        id = HomeFileIds.id(kind, path),
        sourceId = HomeFileIds.SOURCE,
        title = item.title,
        publishedAt = null,
        duration = item.duration,
        author = item.author,
        contentKind = item.contentKind,
        album = item.album,
    )
    return PhoneFileForThePi(PlayableItem(forThePi, PlayHandle.Podcast()), path)
}
