package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.isOnThisPhone
import com.dewijones92.totum.domain.isStill
import com.dewijones92.totum.domain.persisted
import com.dewijones92.totum.domain.playHandleFrom

public sealed interface PhoneShare {
    public data class Ready(val items: List<BackupItem>, val shared: Int) : PhoneShare
    public data class Refused(val itemId: String, val reason: String) : PhoneShare
}

public object PhoneFiles {
    public val homeWifiOnly: String get() = "📱 Only while ${DeviceWord.thisDevice} is on your home Wi-Fi"
    public val noKaraokeYet: String
        get() = "🎤 Karaoke plays on ${DeviceWord.thisDevice} and on a TV near it, not on this device yet"
    public val noKaraokePage: String
        get() = "🎤 This device plays karaoke once ${DeviceWord.thisDevice} has the karaoke page, in Settings"
    public val couldNotShare: String get() = "📱 That file could not be shared from ${DeviceWord.thisDevice}"

    public fun localPathOf(item: BackupItem): String? {
        if (!MediaItemId(item.itemId).isOnThisPhone) return null
        return when (val handle = playHandleFrom(item.playbackType, item.handle)) {
            is PlayHandle.LocalVideo -> handle.localPath
            is PlayHandle.Podcast -> handle.localPath
            is PlayHandle.Video, is PlayHandle.External, is PlayHandle.Karaoke, null -> null
        }?.takeIf { it.isNotBlank() }
    }

    public fun carriesAFile(items: List<BackupItem>): Boolean = items.any { localPathOf(it) != null }

    public suspend fun share(items: List<BackupItem>, shareFile: suspend (path: String) -> String?): PhoneShare {
        var shared = 0
        val out = items.map { item ->
            val path = localPathOf(item) ?: return@map item
            val url = shareFile(path)?.let(HttpUrl::parse)
                ?: return PhoneShare.Refused(item.itemId, couldNotShare)
            shared++
            val (type, handle) = PlayHandle.Podcast(localPath = path, audioUrl = url).persisted()
            item.copy(mediaUrl = url.value, playbackType = type, handle = handle)
        }
        return PhoneShare.Ready(out, shared)
    }
}

public object StillPictures {
    public const val DWELL_MS: Long = 10_000L
    public const val NEEDS_A_SCREEN: String = "a photo needs a screen, and this is a speaker"
    public const val NO_STILLS: String = "this kind of screen cannot show a photo from Totum yet"

    public fun refusal(kind: TargetKind, item: PlayableItem): String? =
        if (item.isStill && !kind.hasPicture) NEEDS_A_SCREEN else null
}
