package com.dewijones92.totum.ui.common

internal enum class PlayOnSheetEmptyReason {
    HOME_UNREACHABLE,
    VPN_BLOCKING,
    NO_TVS_FOUND,
}

internal fun playOnSheetEmptyReason(
    canUseHome: Boolean,
    homeUnreachable: Boolean,
    vpnBlockingLan: Boolean,
): PlayOnSheetEmptyReason = when {
    canUseHome && homeUnreachable -> PlayOnSheetEmptyReason.HOME_UNREACHABLE
    vpnBlockingLan -> PlayOnSheetEmptyReason.VPN_BLOCKING
    else -> PlayOnSheetEmptyReason.NO_TVS_FOUND
}
