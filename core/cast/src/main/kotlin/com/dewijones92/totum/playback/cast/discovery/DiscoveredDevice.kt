package com.dewijones92.totum.playback.cast.discovery

import com.dewijones92.totum.playback.cast.tv.dlna.rendererIdOf

public enum class DiscoveredProtocol {
    TOTUM_TV,
    CHROMECAST,
    DLNA,
    AIRPLAY,
}

public data class DiscoveredDevice(
    public val id: String,
    public val name: String,
    public val host: String,
    public val port: Int,
    public val protocol: DiscoveredProtocol,
    public val model: String? = null,
    public val descriptionUrl: String? = null,
    public val features: String? = null,
    public val deviceId: String? = null,
    public val requiresPairing: Boolean = false,
    public val routeId: String? = null,
    public val alternatives: List<DiscoveredDevice> = emptyList(),
    public val remembered: Boolean = false,
) {
    public val allOptions: List<DiscoveredDevice>
        get() = listOf(this.copy(alternatives = emptyList())) + alternatives

    public fun isTheRendererOf(tvId: String): Boolean =
        protocol == DiscoveredProtocol.DLNA && "uuid:${rendererIdOf(tvId)}" in id
}
