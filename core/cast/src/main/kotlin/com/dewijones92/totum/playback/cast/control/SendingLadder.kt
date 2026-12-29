package com.dewijones92.totum.playback.cast.control

import com.dewijones92.totum.domain.sending.Reason

/** [CONVERTED]: the phone makes the picture into plain H.264 while it is watched. */
public enum class Rung { ORIGINAL, PIECES, OTHER_VERSION, CONVERTED, SOUND_FILE, SOUND_ONLY, WHAT_PLAYS }

public enum class Takes { YES, NO, NOT_SAID }

public enum class SoundSent { ORIGINAL, CONVERTED }

public data class SendingCase(
    public val noOriginal: NoOriginal? = null,
    public val sound: String? = null,
    public val hears: Takes = Takes.NOT_SAID,
    public val choice: SoundSent? = null,
    public val pictureWanted: Boolean = true,
    public val picturePieces: Takes = Takes.NOT_SAID,
    public val hasOtherVersions: Boolean = false,
    public val soundLiesApart: Boolean = false,
    public val soundGoesAlone: Boolean = true,
    public val playsWhatItCan: Boolean = false,
    /** Whether this phone can make the picture into one that nearly every device plays. */
    public val converts: Boolean = false,
    /** A photo. It has no sound, and nothing cuts it into pieces. */
    public val still: Boolean = false,
    /** Subtitles are on, and the device reads none beside a file. */
    public val subtitlesOnlyInPieces: Boolean = false,
    /** Many a device shows black for such a picture and refuses nothing. */
    public val seldomShown: Boolean = false,
    public val refusedBefore: Set<Rung> = emptySet(),
)

public object SendingLadder {

    private val OFTEN_SILENT = setOf(Sounds.DTS, Sounds.DTS_HD, Sounds.TRUE_HD)
    private val SURROUND = OFTEN_SILENT + setOf(Sounds.AC3, Sounds.E_AC3)
    private val CANNOT_BE_GIVEN_LATER = setOf(
        NoOriginal.COMES_APART,
        NoOriginal.A_LIST,
        NoOriginal.ONLY_THE_SOUND_OF_A_FILM,
        NoOriginal.NO_PLACE_TO_FETCH_IT,
        NoOriginal.NOT_IN_PARTS,
        NoOriginal.NOT_READ_IN_TIME,
        NoOriginal.THIS_WAY_CANNOT_CARRY_IT,
    )
    private val NO_REFUSAL = setOf(
        Reason.NOT_FOUND,
        Reason.DID_NOT_CONNECT,
        Reason.NO_ANSWER,
        Reason.DID_NOT_FETCH_IT,
        Reason.LOST,
        Reason.DID_NOT_START,
        Reason.NO_ADDRESS,
        Reason.VPN_IN_THE_WAY,
        Reason.SOURCE_NOT_REACHED,
        Reason.ADDRESS_RAN_OUT,
        Reason.FILE_IS_GONE,
    )

    public fun rungsFor(case: SendingCase): List<Rung> {
        val whole = if (case.noOriginal in CANNOT_BE_GIVEN_LATER) emptyList() else listOf(Rung.ORIGINAL)
        if (case.still) return aStill(case, whole)
        val cut = when {
            case.pictureWanted && case.picturePieces == Takes.NO -> emptyList()
            case.hasOtherVersions -> listOf(Rung.PIECES, Rung.OTHER_VERSION)
            else -> listOf(Rung.PIECES)
        }
        val full = if (originalFirst(case, isLeft = cut.isNotEmpty())) whole + cut else cut + whole
        val inPart = if (case.playsWhatItCan && case.pictureWanted && whole.isNotEmpty()) {
            listOf(Rung.WHAT_PLAYS)
        } else {
            emptyList()
        }
        return (withConverted(full, case) + soundAlone(case) + inPart).ifEmpty { listOf(Rung.PIECES) }
    }

    private fun aStill(case: SendingCase, whole: List<Rung>): List<Rung> {
        val asAFilm = if (case.converts) listOf(Rung.CONVERTED) else emptyList()
        val isTaken = case.noOriginal == null && Rung.ORIGINAL !in case.refusedBefore
        return if (isTaken) whole + asAFilm else asAFilm + whole
    }

    /** Where no refusal would ever come, the converted picture goes first. A person who chose the original gets it. */
    public fun isConvertedFirst(case: SendingCase): Boolean = case.converts && case.pictureWanted &&
        case.seldomShown && case.choice != SoundSent.ORIGINAL

    /** What was refused before comes after the converted picture, so the next film begins without the refusals. */
    private fun withConverted(full: List<Rung>, case: SendingCase): List<Rung> {
        if (!case.converts || !case.pictureWanted) return full
        if (Rung.CONVERTED in case.refusedBefore) return full + Rung.CONVERTED
        if (isConvertedFirst(case)) return listOf(Rung.CONVERTED) + full
        val (refused, open) = full.partition { it in case.refusedBefore }
        return open + Rung.CONVERTED + refused
    }

    public fun movesARung(reason: Reason?): Boolean = reason !in NO_REFUSAL

    public fun isHeard(sound: String?, hears: Takes, choice: SoundSent?): Boolean = when {
        sound !in SURROUND -> hears != Takes.NO
        choice != null -> choice == SoundSent.ORIGINAL
        hears != Takes.NOT_SAID -> hears == Takes.YES
        else -> sound !in OFTEN_SILENT
    }

    public fun canBeChosen(sound: String?): Boolean = sound in SURROUND

    private fun originalFirst(case: SendingCase, isLeft: Boolean): Boolean = when {
        !isLeft -> true
        case.noOriginal != null -> false
        !isHeard(case.sound, case.hears, case.choice) -> false
        case.subtitlesOnlyInPieces && Rung.PIECES !in case.refusedBefore -> false
        Rung.ORIGINAL in case.refusedBefore -> Rung.PIECES in case.refusedBefore
        else -> true
    }

    private fun soundAlone(case: SendingCase): List<Rung> = when {
        !case.pictureWanted || !case.soundGoesAlone -> emptyList()
        !case.soundLiesApart -> listOf(Rung.SOUND_ONLY)
        Rung.SOUND_ONLY in case.refusedBefore -> listOf(Rung.SOUND_FILE, Rung.SOUND_ONLY)
        else -> listOf(Rung.SOUND_ONLY, Rung.SOUND_FILE)
    }
}

public object Sounds {
    public const val AAC: String = "audio/mp4a-latm"
    public const val MP3: String = "audio/mpeg"
    public const val AC3: String = "audio/ac3"
    public const val E_AC3: String = "audio/eac3"
    public const val DTS: String = "audio/vnd.dts"
    public const val DTS_HD: String = "audio/vnd.dts.hd"
    public const val TRUE_HD: String = "audio/true-hd"
    public const val OPUS: String = "audio/opus"
    public const val VORBIS: String = "audio/vorbis"
    public const val FLAC: String = "audio/flac"
    public const val ALAC: String = "audio/alac"

    internal fun ofMatroska(codecId: String): String? = when {
        codecId.startsWith("A_AAC") -> AAC
        codecId == "A_MPEG/L3" -> MP3
        codecId.startsWith("A_AC3") -> AC3
        codecId.startsWith("A_EAC3") -> E_AC3
        codecId == "A_DTS" -> DTS
        codecId.startsWith("A_DTS") -> DTS_HD
        codecId == "A_TRUEHD" || codecId == "A_MLP" -> TRUE_HD
        codecId.startsWith("A_OPUS") -> OPUS
        codecId == "A_VORBIS" -> VORBIS
        codecId == "A_FLAC" -> FLAC
        codecId == "A_ALAC" -> ALAC
        else -> null
    }

    internal fun ofMp4(entry: String): String? = when (entry) {
        "mp4a" -> AAC
        "ac-3" -> AC3
        "ec-3" -> E_AC3
        "dtsc" -> DTS
        "dtsh", "dtsl", "dtse", "dtsx" -> DTS_HD
        "mlpa" -> TRUE_HD
        "Opus" -> OPUS
        "fLaC" -> FLAC
        "alac" -> ALAC
        else -> null
    }

    @Suppress("MagicNumber")
    internal fun ofTransport(streamType: Int): String? = when (streamType) {
        0x03, 0x04 -> MP3
        0x0F, 0x11 -> AAC
        0x81 -> AC3
        0x84, 0x87 -> E_AC3
        0x82 -> DTS
        0x85, 0x86 -> DTS_HD
        0x83 -> TRUE_HD
        else -> null
    }
}
