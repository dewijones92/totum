package com.dewijones92.totum.queue

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Everything that decides whether automatic downloads may fetch right now, as one value.
 *
 * [networkAllows] is the one definition of the Wi-Fi-only rule: the downloader's gate, the queue
 * screen's summary and this window all read it, so the reason the screen gives for "nothing is
 * downloading" cannot differ from the reason the downloader gave for not starting.
 */
data class FetchWindow(val enabled: Boolean, val wifiOnly: Boolean, val metered: Boolean) {
    val networkAllows: Boolean get() = networkAllows(wifiOnly, metered)

    val open: Boolean get() = enabled && networkAllows

    fun describe(): String = "enabled=$enabled wifiOnly=$wifiOnly metered=$metered"

    fun whyOpenedAfter(before: FetchWindow?): String = when {
        before == null -> "the first look at the settings and the network"
        !before.enabled && enabled -> "automatic downloads were switched on"
        before.wifiOnly && !wifiOnly -> "Wi-Fi only was switched off"
        before.metered && !metered -> "the phone joined an unmetered network"
        else -> "the settings or the network changed"
    }

    fun whyClosedAfter(before: FetchWindow?): String = when {
        before == null -> "the first look at the settings and the network"
        before.enabled && !enabled -> "automatic downloads were switched off"
        !before.wifiOnly && wifiOnly -> "Wi-Fi only was switched on"
        !before.metered && metered -> "the phone moved onto a metered network"
        else -> "the settings or the network changed"
    }

    companion object {
        fun networkAllows(wifiOnly: Boolean, metered: Boolean): Boolean = !wifiOnly || !metered

        fun changes(settings: Flow<Pair<Boolean, Boolean>>, metered: Flow<Boolean>): Flow<FetchWindow> =
            combine(settings, metered) { (enabled, wifiOnly), isMetered -> FetchWindow(enabled, wifiOnly, isMetered) }
                .distinctUntilChanged()
    }
}
