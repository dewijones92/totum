package com.dewijones92.totum.domain.sending

private const val SLOWEST_ON_GOOGLE_CAST = 0.5f
private const val FASTEST_ON_GOOGLE_CAST = 2f

/** The speeds that can be asked for this way. Null where it plays at its own speed, whatever was chosen. */
public val SendWay.speeds: ClosedFloatingPointRange<Float>?
    get() = when (this) {
        SendWay.CHROMECAST -> SLOWEST_ON_GOOGLE_CAST..FASTEST_ON_GOOGLE_CAST
        SendWay.TOTUM_TV, SendWay.BROWSER, SendWay.UNKNOWN -> 0f..Float.MAX_VALUE
        SendWay.DLNA, SendWay.AIRPLAY, SendWay.KODI, SendWay.JELLYFIN, SendWay.SPEAKER -> null
    }

/** The app on the TV switches them off. */
public val SendWay.showsCaptions: Boolean get() = this != SendWay.TOTUM_TV
