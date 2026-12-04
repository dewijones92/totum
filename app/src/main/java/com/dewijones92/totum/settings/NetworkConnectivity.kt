package com.dewijones92.totum.settings

import com.dewijones92.totum.data.download.Connectivity
import com.dewijones92.totum.data.download.Signal
import kotlinx.coroutines.flow.Flow

class NetworkConnectivity(private val network: NetworkStatus) : Connectivity {
    override fun now(): Signal = Signal(online = network.isOnline(), metered = network.isMetered())

    override fun changes(): Flow<Signal> = network.signalChanges()
}
