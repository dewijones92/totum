package com.dewijones92.totum.playback.cast.control

public data class FileKind(
    public val type: String,
    public val codec: String? = null,
    public val sound: String? = null,
    /** Only for H.264 with more than the usual eight, which hardly any TV shows. */
    public val bits: Int? = null,
) {
    public val still: Boolean get() = type.startsWith("image/")
    public val picture: Boolean get() = still || type.startsWith("video/")

    override fun toString(): String =
        listOfNotNull(type, codec, bits?.let { "$it bits" }, sound.takeIf { picture }).joinToString(" ")
}

public data class FileFacts(
    public val kind: FileKind,
    public val bytes: Long,
    public val durationMs: Long? = null,
)

/** A subtitle file that lies beside a film. */
public data class SubtitlesBeside(
    public val url: String,
    public val type: String,
    public val language: String?,
)

public class CastLoad(
    public val url: String,
    public val contentType: String,
    public val title: String,
    public val startAtMs: Long,
    public val picture: Boolean,
    public val file: FileFacts? = null,
    public val ifRefused: ((atMs: Long) -> NextWay)? = null,
    public val ifItPlays: ((without: List<CannotPlay>) -> Unit)? = null,
    /** Whether it is the source and not the device. Null when it is not. Asks the source, so it can take a while. */
    public val sourceTrouble: (() -> WhyItFailed?)? = null,
    /** Only on the last way, when every way that gives both was refused. */
    public val playWhatYouCan: Boolean = false,
    /** Only for a [file], and only while subtitles are on: what is cut into pieces has them inside. */
    public val subtitles: SubtitlesBeside? = null,
)

public sealed interface NextWay {
    public class Go(public val what: CastLoad) : NextWay
    public class Over(public val why: WhyItFailed) : NextWay
}

public enum class NoOriginal(public val why: String) {
    NO_SCREEN("the device has no screen, so its sound goes on being worked on here"),
    COMES_APART("its picture and its sound come apart"),
    A_LIST("it is live, or a list of pieces"),
    ONLY_THE_SOUND_OF_A_FILM("only the sound of a film was asked for"),
    NO_PLACE_TO_FETCH_IT("there is no address a device can reach"),
    NOT_IN_PARTS("its length is not known, or no part of it can be asked for"),
    NOT_READ_IN_TIME("its first bytes did not come in time"),
    NOT_ON_ITS_LIST("the device does not list this kind of file"),
    THIS_WAY_CANNOT_CARRY_IT("this way to the device does not carry this kind of file"),
}

public fun interface TakesFiles {
    public fun takes(file: FileKind): TakesFile
    public val takesNone: NoOriginal? get() = null
    public fun hears(sound: String): Takes = Takes.NOT_SAID
    public val saysItTakes: String? get() = null

    /** Whether it says of itself that it shows a film with so many [FileKind.bits]. */
    public fun listsTheBitsOf(file: FileKind): Boolean = false

    /** Whether it reads a subtitle file beside a film. Null where a file cannot be told of one. */
    public val readsSubtitlesBeside: Takes? get() = null

    /** Whether it can be asked to play the picture without the sound, or the sound without the picture. */
    public val playsWhatItCan: Boolean get() = false
}

public sealed interface TakesFile {
    public data class As(public val type: String) : TakesFile
    public data class No(public val why: NoOriginal) : TakesFile
}
