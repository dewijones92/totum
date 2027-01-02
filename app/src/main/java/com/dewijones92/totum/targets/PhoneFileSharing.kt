package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.PhoneFiles
import com.dewijones92.totum.data.targets.PhoneShare
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.isKaraoke
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.cast.HomeLan
import com.dewijones92.totum.playback.cast.HomeLanProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface PhoneFileSharing {
    suspend fun onHomeWifi(): Boolean?

    suspend fun share(path: String): String?

    companion object {
        val NONE: PhoneFileSharing = object : PhoneFileSharing {
            override suspend fun onHomeWifi(): Boolean = false

            override suspend fun share(path: String): String? = null
        }
    }
}

class HomeWifiPhoneFiles(
    private val probe: HomeLanProbe = HomeLanProbe({ HomeLan.address() }),
    private val controller: PlaybackController,
) : PhoneFileSharing {
    override suspend fun onHomeWifi(): Boolean? = withContext(Dispatchers.IO) { probe.onHomeLan() }

    override suspend fun share(path: String): String? = controller.sharePhoneFile(path)
}

internal sealed interface Prepared {
    data class Send(val request: TargetQueueRequest) : Prepared
    data class Refuse(val reason: String) : Prepared
}

/** Why [asked] cannot be sent from where this phone is, before anything is done for it. */
internal suspend fun PhoneFileSharing.refusal(
    label: String,
    asked: TargetQueueRequest,
    /** Null for a device that the home server does not play for. */
    karaoke: KaraokeOnDevices?,
): String? {
    val noKaraoke = if (asked.items.any { it.isKaraoke }) karaoke?.whyNot() else null
    if (noKaraoke != null) {
        Diag.warn("targets", "dewidebug $label: refusing karaoke songs: $noKaraoke")
        return noKaraoke
    }
    val files = asked.items.count { PhoneFiles.localPathOf(it) != null }
    if (files == 0) return null
    val onHomeWifi = onHomeWifi()
    Diag.log(
        "targets",
        "dewidebug $label: $files of ${asked.items.size} item(s) are files on this phone; " +
            "on the home Wi-Fi = ${onHomeWifi ?: "not known (no home address learned yet), so allowed"}",
    )
    if (onHomeWifi == false) {
        Diag.warn("targets", "dewidebug $label: refusing $files phone file(s): this phone is not on the home Wi-Fi")
        return PhoneFiles.homeWifiOnly
    }
    return null
}

internal suspend fun PhoneFileSharing.prepared(
    label: String,
    asked: TargetQueueRequest,
    karaoke: KaraokeOnDevices?,
): Prepared {
    val request = karaoke?.asTold(asked) ?: asked
    if (request.items.none { PhoneFiles.localPathOf(it) != null }) return Prepared.Send(request)
    return when (val shared = PhoneFiles.share(request.items, ::share)) {
        is PhoneShare.Ready -> {
            Diag.log("targets", "dewidebug $label: ${shared.shared} phone file(s) shared at a keyed home address")
            Prepared.Send(request.copy(items = shared.items))
        }
        is PhoneShare.Refused -> {
            Diag.warn("targets", "dewidebug $label: ${shared.itemId} could not be shared; nothing is sent")
            Prepared.Refuse(shared.reason)
        }
    }
}
