package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.sending.Plays
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol

/** [saidByIt] is for a device that named what it plays itself, as a browser does. */
public fun CastScreen.plays(saidByIt: Boolean = false): Plays {
    val shapes = VideoCodecFamily.entries.filter { it in codecs }
        .map { Shape(codec = it.name, height = maxHeightOf(it)) }
    return when {
        saidByIt -> Plays.SaidByIt(shapes)
        known -> Plays.KnownForTheModel(model, shapes)
        else -> Plays.Guessed(shapes)
    }
}

/**
 * [model] is the one the device gave when it was asked, where that differs from what the search found. [screen] is what
 * a device said it can show, where it says that.
 */
public fun DiscoveredDevice.receiver(model: String? = this.model, screen: CastScreen? = null): Receiver = Receiver(
    name = name,
    way = when (protocol) {
        DiscoveredProtocol.CHROMECAST -> SendWay.CHROMECAST
        DiscoveredProtocol.DLNA -> SendWay.DLNA
        DiscoveredProtocol.AIRPLAY -> SendWay.AIRPLAY
        DiscoveredProtocol.TOTUM_TV -> SendWay.TOTUM_TV
    },
    model = model,
    plays = screen?.plays(saidByIt = true) ?: CastScreen.of(model).plays(),
)
