package com.dewijones92.totum.domain

import com.dewijones92.totum.common.HttpUrl

public enum class Picture { YES, NO, UNKNOWN }

public val MediaItem.picture: Picture
    get() = when {
        pillar == MediaKind.VIDEO || opensExternally || isKaraoke -> Picture.YES
        phoneMediaKind == PhoneMediaKind.VIDEO || phoneMediaKind == PhoneMediaKind.PHOTO -> Picture.YES
        phoneMediaKind == PhoneMediaKind.AUDIO -> Picture.NO
        else -> pictureOf(id.value, mediaUrl?.value)
    }

public fun pictureOf(id: String, address: String?): Picture = when {
    id.startsWith(JellyfinIds.PREFIX) -> Picture.YES
    HomeFileIds.kindOf(id) == PhoneMediaKind.VIDEO -> Picture.YES
    HomeFileIds.kindOf(id) == PhoneMediaKind.AUDIO -> Picture.NO
    else -> address?.let(::pictureAt) ?: Picture.UNKNOWN
}

public val PlayableItem.picture: Picture
    get() = when (handle) {
        is PlayHandle.Video, is PlayHandle.LocalVideo, is PlayHandle.External, is PlayHandle.Karaoke -> Picture.YES
        is PlayHandle.Podcast -> item.picture
    }

public val PlayableItem.offersListenAndWatch: Boolean
    get() = item.offersListenAndWatch(pillar) || picture == Picture.YES

public val PlayableItem.pictureForSwitching: Picture
    get() = if (offersListenAndWatch) Picture.YES else picture

public fun PlayableItem.listensWithThePictureOff(route: PlayRoute.AudioStream, listening: Boolean): Boolean =
    listening && pictureForSwitching != Picture.NO && !route.viaAudioOnlyUrl

public fun MediaItem.offersDownloadChoice(pillar: MediaKind = this.pillar): Boolean =
    pillar == MediaKind.VIDEO && contentKind != MediaContentKind.MUSIC

public fun MediaItem.offersListenAndWatch(pillar: MediaKind = this.pillar): Boolean =
    pillar == MediaKind.VIDEO || picture == Picture.YES

public fun pictureAt(url: HttpUrl): Picture = pictureAt(url.value)

public fun pictureAt(address: String): Picture =
    pictureOfFileName(address.substringBefore('?').substringBefore('#').substringAfterLast('/'))

public fun pictureOfFileName(name: String): Picture {
    val extension = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
    return when (extension) {
        in VIDEO_EXTENSIONS -> Picture.YES
        in AUDIO_EXTENSIONS -> Picture.NO
        else -> Picture.UNKNOWN
    }
}

public val VIDEO_EXTENSIONS: Set<String> = setOf("mkv", "mp4", "m4v", "mov", "webm", "avi", "ts", "3gp")
public val AUDIO_EXTENSIONS: Set<String> = setOf("mp3", "m4a", "m4b", "aac", "ogg", "oga", "opus", "wav", "flac")
