package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.playback.cast.airplay.AirPlayControl
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.DlnaControl
import java.io.File

internal enum class Shows { FILM, SONG, PHOTO, NOTHING }

internal enum class Kind(val label: String, val shows: Shows) {
    SONG("a song", Shows.SONG),
    SAVED_FILM("a film saved on the phone (H.264)", Shows.FILM),
    FILM_WITH_CAPTIONS("the same film with captions switched on, that are read on the screen", Shows.FILM),
    KARAOKE("a karaoke film from its page", Shows.FILM),
    PHONE_VIDEO("a video from the phone's camera (HEVC)", Shows.FILM),
    UPRIGHT_VIDEO("the same, filmed upright", Shows.FILM),
    FILM_IN_PIECES("a film in pieces, picture and sound in one file", Shows.FILM),
    PIECES_WITH_NO_INDEX("the same, with no index", Shows.FILM),
    YOUTUBE("a video whose picture and sound come apart, as YouTube gives it", Shows.FILM),
    YOUTUBE_SOUND("only the sound of such a video", Shows.SONG),
    SONG_WITH_A_VIDEO("a song that has a video", Shows.FILM),
    LIVE("a live stream", Shows.FILM),
    PODCAST("a podcast from the web", Shows.SONG),
    PHOTO("a photo", Shows.PHOTO),
}

internal enum class Step(val label: String) {
    START("start"),
    KEPT_PLACE("kept place"),
    SEEK("seek"),
    PAUSE("pause and on"),
    NEXT("next"),
    END("one end"),
    QUEUE("queue goes on"),
    SOUND_FIRST("sound, then its picture"),
    ;

    fun appliesTo(kind: Kind): Boolean = when (kind) {
        Kind.PHOTO, Kind.UPRIGHT_VIDEO -> this == START
        Kind.LIVE -> this == START || this == NEXT || this == END
        Kind.SONG -> this != SOUND_FIRST
        Kind.SAVED_FILM -> true
        Kind.FILM_WITH_CAPTIONS -> this == START || this == KEPT_PLACE || this == SEEK || this == SOUND_FIRST
        Kind.YOUTUBE, Kind.SONG_WITH_A_VIDEO -> this != QUEUE
        else -> this != QUEUE && this != SOUND_FIRST
    }
}

internal class Gap(private val kinds: Set<Kind>, private val steps: Set<Step>, val why: String) {
    fun covers(kind: Kind, step: Step): Boolean = kind in kinds && step in steps
}

internal class Seen(val shows: Shows, val title: String?, val positionMs: Long?) {
    override fun toString() = "$shows \"${title ?: "no title"}\" at ${positionMs ?: "its own word only"}"
}

internal interface Receiver {
    val name: String
    val gaps: List<Gap>
    val decoder: DecoderWatch
    fun control(): CastControl = DlnaControl(wanted("TOTUM_RECEIVER_DESCRIPTION"), name)
    fun seen(): Seen
    fun screenshot(to: File)
}

internal fun receiverNamed(name: String): Receiver = when (name) {
    "castbay" -> CastBay()
    "castbay-airplay" -> CastBayOverAirPlay()
    "kodi-android" -> Kodi("Kodi for Android", ::androidScreen, KODI_GAPS + ANDROID_KODI_GAPS, EmulatorDecoder())
    "kodi-ubuntu" -> Kodi("Kodi from Ubuntu", ::virtualScreen, KODI_GAPS, NoEmulator)
    else -> error("no receiver is called $name")
}

private const val NO_PHOTOS = "Totum sends no photo over DLNA yet"

private val PHOTO_GAP = Gap(setOf(Kind.PHOTO), Step.entries.toSet(), NO_PHOTOS)

private val ANDROID_KODI_GAPS = listOf(
    Gap(
        setOf(Kind.YOUTUBE, Kind.SONG_WITH_A_VIDEO),
        setOf(Step.KEPT_PLACE, Step.SEEK, Step.PAUSE, Step.SOUND_FIRST),
        "Kodi 21.3 for Android loses any list of fMP4 pieces at a jump; the plain file and TS pieces work",
    ),
)

private val KODI_GAPS = listOf(PHOTO_GAP)

internal class CastBay : Receiver {
    override val name = "CastBay"
    override val gaps = listOf(PHOTO_GAP)
    override val decoder = EmulatorDecoder()

    override fun seen(): Seen {
        val loaded = said("adb", "logcat", "-d", "-s", "AirPlayManager:I").lines()
            .mapNotNull(LOADED::find).lastOrNull() ?: return Seen(Shows.NOTHING, null, null)
        val (screen, title) = loaded.destructured
        return Seen(if (screen == "video") Shows.FILM else Shows.SONG, title, null)
    }

    override fun screenshot(to: File) = androidScreen(to)

    private companion object {
        val LOADED = Regex("""DLNA (video|music): ⟦(.*?)⟧ · """)
    }
}

internal class CastBayOverAirPlay : Receiver {
    override val name = "CastBay over AirPlay"
    override val gaps = listOf(
        Gap(setOf(Kind.PHOTO), Step.entries.toSet(), "Totum sends no photo over AirPlay yet"),
        Gap(
            setOf(Kind.FILM_WITH_CAPTIONS),
            Step.entries.toSet(),
            "CastBay never asks for the captions in a list over AirPlay; it shows those of the same list over DLNA",
        ),
    )
    override val decoder = EmulatorDecoder()

    override fun control() = AirPlayControl("127.0.0.1", name, wanted("TOTUM_AIRPLAY_PORT").toInt())

    override fun seen(): Seen {
        val lines = said("adb", "logcat", "-d", "-s", "CastBayHls:I").lines()
        val last = lines.drop(lines.indexOfLast { "Playing " in it }.takeIf { it >= 0 } ?: lines.size)
        return when {
            last.isEmpty() || last.any { "Playback failed" in it || "Playback ended" in it } -> Shows.NOTHING
            last.any { "Video quality" in it } -> Shows.FILM
            else -> Shows.SONG
        }.let { Seen(it, null, null) }
    }

    override fun screenshot(to: File) = androidScreen(to)
}

internal fun wanted(name: String): String = checkNotNull(System.getenv(name)) { "$name is not set" }

internal fun said(vararg command: String): String {
    val process = ProcessBuilder(*command).redirectErrorStream(true).start()
    return process.inputStream.bufferedReader().use { it.readText() }.also { process.waitFor() }
}

private fun androidScreen(to: File) {
    ProcessBuilder("adb", "exec-out", "screencap", "-p").redirectOutput(to).start().waitFor()
}

private fun virtualScreen(to: File) {
    said(
        "ffmpeg", "-y", "-loglevel", "error", "-f", "x11grab", "-video_size", "1280x720",
        "-i", wanted("DISPLAY"), "-frames:v", "1", to.path,
    )
}
