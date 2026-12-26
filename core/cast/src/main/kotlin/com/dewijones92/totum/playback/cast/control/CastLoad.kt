package com.dewijones92.totum.playback.cast.control

public data class FileKind(public val type: String, public val codec: String? = null) {
    public val picture: Boolean get() = type.startsWith("video/")

    override fun toString(): String = listOfNotNull(type, codec).joinToString(" ")
}

public data class FileFacts(
    public val kind: FileKind,
    public val bytes: Long,
    public val durationMs: Long? = null,
)

public class CastLoad(
    public val url: String,
    public val contentType: String,
    public val title: String,
    public val startAtMs: Long,
    public val picture: Boolean,
    public val file: FileFacts? = null,
    public val ifRefused: ((atMs: Long) -> InsteadOfIt?)? = null,
)

public class InsteadOfIt(public val what: CastLoad, public val theDeviceWouldNot: Boolean)

public enum class NoOriginal(public val why: String) {
    NO_SCREEN("the device has no screen, so its sound goes on being worked on here"),
    COMES_APART("its picture and its sound come apart"),
    A_LIST("it is live, or a list of pieces"),
    A_FILM_IN_PIECES("it is a film in pieces, and a device can lose such a file at a jump"),
    ONLY_THE_SOUND_OF_A_FILM("only the sound of a film was asked for"),
    NO_PLACE_TO_FETCH_IT("there is no address a device can reach"),
    NOT_IN_PARTS("its length is not known, or no part of it can be asked for"),
    NOT_READ_IN_TIME("its first bytes did not come in time"),
    NOT_ON_ITS_LIST("the device does not list this kind of file"),
    THIS_WAY_CANNOT_CARRY_IT("this way to the device does not carry this kind of file"),
    REFUSED_BEFORE("the device refused this kind of file before"),
}

public fun interface TakesFiles {
    public fun takes(file: FileKind): TakesFile
    public val takesNone: NoOriginal? get() = null
}

public sealed interface TakesFile {
    public data class As(public val type: String) : TakesFile
    public data class No(public val why: NoOriginal) : TakesFile
}
