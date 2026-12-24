package com.dewijones92.totum.data.download

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

public data class Signal(val online: Boolean, val metered: Boolean)

public interface Connectivity {

    public fun now(): Signal

    public fun changes(): Flow<Signal>

    public companion object {
        public val ALWAYS_ONLINE: Connectivity = object : Connectivity {
            override fun now(): Signal = Signal(online = true, metered = false)

            override fun changes(): Flow<Signal> = emptyFlow()
        }
    }
}

public enum class DownloadOrigin { HAND, AUTOMATIC, WIFI_ONLY }

internal fun DownloadOrigin.mayUse(signal: Signal, automaticMayUse: (Signal) -> Boolean): Boolean = when (this) {
    DownloadOrigin.HAND -> true
    DownloadOrigin.WIFI_ONLY -> !signal.metered
    DownloadOrigin.AUTOMATIC -> automaticMayUse(signal)
}
