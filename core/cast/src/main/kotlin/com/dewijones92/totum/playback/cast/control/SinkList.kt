package com.dewijones92.totum.playback.cast.control

internal class SinkList(sink: String) {

    private val listed = sink.split(',').mapNotNull { entry ->
        entry.trim().split(':').getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun spellingOf(type: String): String? {
        val names = OTHER_NAMES.firstOrNull { type in it } ?: setOf(type)
        return when {
            listed.isEmpty() -> type
            else -> listed.firstOrNull { it.equals(type, ignoreCase = true) }
                ?: listed.firstOrNull { it.lowercase() in names }
                ?: type.takeIf { "*" in listed || "${type.substringBefore('/')}/*" in listed }
        }
    }

    fun hears(sound: String): Takes {
        val names = SOUND_NAMES.firstOrNull { sound in it } ?: setOf(sound)
        return if (listed.any { it.lowercase() in names }) Takes.YES else Takes.NOT_SAID
    }

    /** Null when it lists nothing that says so. */
    fun subtitles(): String? = listed.firstOrNull { it.lowercase() in SUBTITLE_NAMES }

    fun readsSubtitles(): Takes = when {
        listed.isEmpty() -> Takes.NOT_SAID
        subtitles() != null || "*" in listed -> Takes.YES
        else -> Takes.NO
    }

    companion object {
        private val SUBTITLE_NAMES =
            setOf("text/srt", "text/x-srt", "application/srt", "application/x-subrip", "text/x-subrip", "smi/caption")
        private val SOUND_NAMES = listOf(
            setOf(Sounds.DTS, "audio/x-dts", "audio/dts"),
            setOf(Sounds.DTS_HD, "audio/x-dts-hd", "audio/dts-hd"),
            setOf(Sounds.TRUE_HD, "audio/truehd", "audio/x-truehd", "audio/vnd.dolby.mlp"),
            setOf(Sounds.AC3, "audio/x-ac3", "audio/ac-3", "audio/vnd.dolby.dd-raw"),
            setOf(Sounds.E_AC3, "audio/x-eac3", "audio/eac-3", "audio/e-ac-3"),
        )
        val OTHER_NAMES = listOf(
            setOf("video/x-matroska", "video/matroska", "video/x-mkv", "video/mkv"),
            setOf("video/x-msvideo", "video/msvideo", "video/avi", "video/x-avi"),
            setOf("video/x-flv", "video/flv"),
            setOf("video/mp2t", "video/x-mpegts", "video/ts"),
            setOf("video/mpeg", "video/mpg", "video/x-mpeg"),
            setOf("audio/mpeg", "audio/mp3", "audio/x-mp3", "audio/x-mpeg"),
            setOf("audio/mp4", "audio/m4a", "audio/x-m4a"),
            setOf("audio/aac", "audio/x-aac", "audio/aacp", "audio/vnd.dlna.adts"),
            setOf("audio/flac", "audio/x-flac"),
            setOf("audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave"),
            setOf("audio/ogg", "audio/x-ogg", "application/ogg"),
            setOf("audio/aiff", "audio/x-aiff"),
        )
    }
}
