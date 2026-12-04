package com.dewijones92.totum.targets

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
