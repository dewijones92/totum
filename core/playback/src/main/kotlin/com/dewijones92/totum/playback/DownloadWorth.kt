package com.dewijones92.totum.playback

import com.dewijones92.totum.common.AudioTrackTag
import java.net.URLDecoder

internal data class OfferedSound(val itag: String, val length: Long, val xtags: String)

internal object DownloadWorth {
    private val FULL_SOUND = setOf("140", "141", "171", "172", "251", "774")
    private val TRACK_KEYS = setOf("acont", "lang")

    fun refusal(sound: OfferedSound, wantedLanguages: List<String>, longest: Long): String? {
        val tags = runCatching { URLDecoder.decode(sound.xtags, Charsets.UTF_8.name()) }.getOrDefault(sound.xtags)
        val altered = tags.split(':').filter { it.isNotBlank() && it.substringBefore('=').lowercase() !in TRACK_KEYS }
        return when {
            sound.itag !in FULL_SOUND -> "itag ${sound.itag} is not one of YouTube's full-quality sounds"
            altered.isNotEmpty() -> "it is an altered version of the sound (${altered.joinToString()})"
            sound.length > longest ->
                "its ${sound.length} bytes are more than the $longest the playback cache can hold beside other streams"
            else -> trackRefusal(AudioTrackTag.fromXtags(tags), wantedLanguages.firstOrNull { it.isNotBlank() })
        }
    }

    fun roomRefusal(length: Long, held: Long, free: Long): String? {
        val needed = (length - held).coerceAtLeast(0) + length
        return if (free >= needed) null else "the phone has $free bytes free and the cache and the copy need $needed"
    }

    private fun trackRefusal(track: AudioTrackTag, wanted: String?): String? = when {
        wanted == null -> if (track.dubbed) "it is a dubbed track and no language was asked for" else null
        track.languageCode == null -> if (track.dubbed) "it is a dubbed track that names no language" else null
        track.speaks(wanted) -> null
        else -> "its track is ${track.languageCode} and a download looks for $wanted first"
    }
}
