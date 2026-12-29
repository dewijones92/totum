package com.dewijones92.totum.common

/** What is inside a file that is fetched. */
public enum class Carries(public val words: String) {
    SOUND("🎧 sound by itself"),
    PICTURE("🖼️ a picture without its sound"),
    FILM("🎬 a film with its sound"),
}

/**
 * What a site or a stream address says about the file that is being fetched. A fact nobody told is null, never guessed.
 */
public data class FetchedFormat(
    public val carries: Carries,
    /** The site's own name for it, YouTube's itag for one. */
    public val id: String? = null,
    public val container: String? = null,
    public val audioCodec: String? = null,
    public val videoCodec: String? = null,
    public val kbps: Int? = null,
    public val height: Int? = null,
    public val sizeBytes: Long? = null,
    public val language: String? = null,
    public val lengthSeconds: Long? = null,
) {
    /** One line for the log, with only the facts that are known. */
    public fun inWords(): String = listOfNotNull(
        carries.words,
        id?.let { "format $it" },
        container,
        videoCodec,
        audioCodec,
        height?.let { "${it}p" },
        kbps?.let { "$it kbit/s" },
        language?.let { "language $it" },
        sizeBytes?.let { "$it bytes" },
    ).joinToString(", ")
}

/** The film that this picture and [sound] become. The container is not known when theirs differ. */
public fun FetchedFormat.withSound(sound: FetchedFormat): FetchedFormat = copy(
    carries = Carries.FILM,
    id = listOfNotNull(id, sound.id).takeIf { it.isNotEmpty() }?.joinToString("+"),
    container = container.takeIf { it == sound.container || (it == "mp4" && sound.container == "m4a") },
    audioCodec = sound.audioCodec,
    kbps = kbps?.let { picture -> sound.kbps?.let { picture + it } },
    sizeBytes = sizeBytes?.let { picture -> sound.sizeBytes?.let { picture + it } },
    language = sound.language ?: language,
)

/** How many formats a site had to choose from, by what is inside them. */
public data class OfferedFormats(public val sounds: Int, public val films: Int, public val pictures: Int) {
    public fun inWords(): String =
        "$sounds sound(s) by themselves, $films film(s) with sound, $pictures picture(s) alone"
}
