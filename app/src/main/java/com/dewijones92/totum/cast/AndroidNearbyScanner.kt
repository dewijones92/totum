package com.dewijones92.totum.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.LogOnChange
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.playback.cast.CastVpnCheck
import com.dewijones92.totum.playback.cast.WifiLanNetwork
import com.dewijones92.totum.playback.cast.discovery.AirPlayFeatures
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.discovery.KeptThroughMisses
import com.dewijones92.totum.playback.cast.discovery.NearbyDeduplicator
import com.dewijones92.totum.playback.cast.discovery.SsdpDiscovery
import com.dewijones92.totum.playback.cast.tv.TvWire
import com.dewijones92.totum.ui.cast.needsLocalNetwork
import com.google.android.gms.cast.CastDevice
import com.google.android.gms.cast.CastMediaControlIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

internal data class NearbyMergeCounts(
    val chromecasts: Int,
    val airplays: Int,
    val dlnas: Int,
    val atHome: Boolean,
    val homeHosts: Int,
    val homeLabels: Int,
    val shown: Int,
    val tvs: Int = 0,
) {
    fun line(): String =
        "dewidebug nearby scan merged: raw=${tvs + chromecasts + airplays + dlnas} (tv=$tvs, cc=$chromecasts, " +
            "ap=$airplays, dlna=$dlnas) atHome=$atHome homeHosts=$homeHosts homeLabels=$homeLabels -> shown=$shown"
}

interface NearbyScanner {
    val devices: StateFlow<List<DiscoveredDevice>>
    val vpnBlockingLan: StateFlow<Boolean>
    val vpnActive: StateFlow<Boolean>
    suspend fun selectChromecastRoute(routeId: String): Boolean
    fun letGoOfChromecastRoute(routeId: String)
}

class EmptyNearbyScanner(
    initial: List<DiscoveredDevice> = emptyList(),
    initialVpnBlocking: Boolean = false,
    initialVpnActive: Boolean = initialVpnBlocking,
) : NearbyScanner {
    val mutableDevices: MutableStateFlow<List<DiscoveredDevice>> = MutableStateFlow(initial)
    override val devices: StateFlow<List<DiscoveredDevice>> = mutableDevices
    val mutableVpnBlockingLan: MutableStateFlow<Boolean> = MutableStateFlow(initialVpnBlocking)
    override val vpnBlockingLan: StateFlow<Boolean> = mutableVpnBlockingLan
    val mutableVpnActive: MutableStateFlow<Boolean> = MutableStateFlow(initialVpnActive)
    override val vpnActive: StateFlow<Boolean> = mutableVpnActive
    val selectedRoutes: MutableList<String> = mutableListOf()
    val letGoRoutes: MutableList<String> = mutableListOf()
    var onSelected: (String) -> Boolean = { true }

    override suspend fun selectChromecastRoute(routeId: String): Boolean {
        selectedRoutes += routeId
        return onSelected(routeId)
    }

    override fun letGoOfChromecastRoute(routeId: String) {
        letGoRoutes += routeId
    }
}

/**
 * Lifecycle-aware Android LAN scanner combining Chromecast (`MediaRouter`), AirPlay (`NsdManager`),
 * and DLNA (`SsdpDiscovery` under `MulticastLock`) into one deduplicated [StateFlow].
 *
 * Uses [SharingStarted.WhileSubscribed] so scanning starts ONLY while a picker/observer is subscribed
 * and tears down completely when idle (zero background battery drain). It also rests while [searchWanted]
 * is false, keeping the last list.
 */
class AndroidNearbyScanner(
    private val context: Context,
    homeTargets: StateFlow<List<TargetState>>,
    atHome: StateFlow<Boolean>,
    scope: CoroutineScope,
    searchWanted: Flow<Boolean> = flowOf(true),
    private val ssdpScan: (NetworkInterface?) -> List<DiscoveredDevice>? = { iface ->
        val app = context.applicationContext
        val wifiNetwork = WifiLanNetwork.activeWifiNetwork(app)
        SsdpDiscovery.scan(
            http = WifiLanNetwork.upnpHttp(app),
            bindInterface = iface,
            bindSocket = { socket -> WifiLanNetwork.bindSocket(app, socket, wifiNetwork) },
        )
    },
) : NearbyScanner {

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    override val devices: StateFlow<List<DiscoveredDevice>> = combine(
        chromecastFlow(),
        serviceFlow(),
        dlnaFlow(),
        homeTargets,
        atHome,
    ) { chromecasts, services, dlnas, allStates, isAtHome ->
        val homeStates = allStates.filterNot { it.target.fromAnywhere }
        val raw = chromecasts + services + dlnas
        val homeHosts = if (isAtHome) {
            homeStates.mapNotNull { it.target.host?.takeIf(String::isNotBlank) }.toSet()
        } else {
            emptySet()
        }
        val homeLabels = if (isAtHome) homeStates.map { it.target.label }.toSet() else emptySet()
        val merged = NearbyDeduplicator.deduplicate(
            discovered = raw,
            configuredHomeHosts = homeHosts,
            configuredHomeLabels = homeLabels,
        )
        logNearbyMerge(
            NearbyMergeCounts(
                chromecasts = chromecasts.size,
                airplays = services.count { it.protocol == DiscoveredProtocol.AIRPLAY },
                dlnas = dlnas.size,
                atHome = isAtHome,
                homeHosts = homeHosts.size,
                homeLabels = homeLabels.size,
                shown = merged.size,
                tvs = services.count { it.protocol == DiscoveredProtocol.TOTUM_TV },
            ),
        )
        merged
    }.pausedUnless(searchWanted).stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    override val vpnBlockingLan: StateFlow<Boolean> = vpnStateFlow { CastVpnCheck.isVpnBlockingLan(appContext) }
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    override val vpnActive: StateFlow<Boolean> = vpnStateFlow { CastVpnCheck.isVpnActive(appContext) }
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    private fun vpnStateFlow(read: () -> Boolean): Flow<Boolean> = callbackFlow {
        fun check() {
            trySend(runCatching(read).getOrDefault(false))
        }
        check()
        val cm = appContext.getSystemService(ConnectivityManager::class.java)
        if (cm == null) {
            awaitClose {}
            return@callbackFlow
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = check()
            override fun onLost(network: Network) = check()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = check()
        }
        val request = NetworkRequest.Builder()
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }
            .onFailure { Diag.warn(TAG, "dewidebug nearby VPN monitor failed: ${it.message}") }
        awaitClose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }

    override suspend fun selectChromecastRoute(routeId: String): Boolean = withContext(Dispatchers.Main) {
        val router = MediaRouter.getInstance(appContext)
        val route = router.routes.firstOrNull { it.id == routeId } ?: run {
            Diag.warn(TAG, "dewidebug nearby chromecast route $routeId no longer available")
            return@withContext false
        }
        Diag.log(TAG, "dewidebug nearby selecting Chromecast route \"${route.name}\" ($routeId)")
        router.selectAfresh(route)
        true
    }

    override fun letGoOfChromecastRoute(routeId: String) {
        main.post {
            val router = MediaRouter.getInstance(appContext)
            val stillSelected = router.selectedRoute.id == routeId
            Diag.log(TAG, "dewidebug nearby letting go of route $routeId [still selected=$stillSelected]")
            if (stillSelected) router.unselect(MediaRouter.UNSELECT_REASON_STOPPED)
        }
    }

    private fun chromecastFlow(): Flow<List<DiscoveredDevice>> = callbackFlow {
        if (needsLocalNetwork(appContext)) {
            Diag.log(TAG, "dewidebug nearby Chromecast scan skipped: local network permission needed")
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val selector = MediaRouteSelector.Builder()
            .addControlCategory(
                CastMediaControlIntent.categoryForCast(
                    CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID,
                ),
            )
            .build()
        val emitRoutes: (MediaRouter) -> Unit = { router ->
            val found = router.routes
                .filter { !it.isDefault && it.matchesSelector(selector) }
                .map { route -> route.toChromecastDevice() }
            trySend(found)
        }
        val callback = object : MediaRouter.Callback() {
            override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = emitRoutes(router)
            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = emitRoutes(router)
            override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = emitRoutes(router)
        }
        main.post {
            runCatching {
                val router = MediaRouter.getInstance(appContext)
                Diag.log(TAG, "dewidebug nearby Chromecast MediaRouter discovery started")
                router.addCallback(selector, callback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
                emitRoutes(router)
            }.onFailure { err ->
                Diag.warn(TAG, "dewidebug nearby Chromecast discovery unavailable: ${err.message}")
                trySend(emptyList())
            }
        }
        awaitClose {
            main.post {
                runCatching {
                    MediaRouter.getInstance(appContext).removeCallback(callback)
                    Diag.log(TAG, "dewidebug nearby Chromecast MediaRouter discovery stopped")
                }
            }
        }
    }

    private fun serviceFlow(): Flow<List<DiscoveredDevice>> = combine(
        serviceFlow(Sought(AIRPLAY_SERVICE_TYPE, "AirPlay", ::airPlayDeviceFrom)).onStart { emit(emptyList()) },
        serviceFlow(Sought(TvWire.SERVICE_TYPE, "Totum TV", ::totumTvFrom)).onStart { emit(emptyList()) },
    ) { airplays, tvs -> tvs + airplays }

    private class Sought(
        val type: String,
        val kind: String,
        val read: (String, String, Int, Map<String, ByteArray?>) -> DiscoveredDevice?,
    )

    private fun serviceFlow(sought: Sought): Flow<List<DiscoveredDevice>> = callbackFlow {
        val kind = sought.kind
        if (needsLocalNetwork(appContext)) {
            Diag.log(TAG, "dewidebug nearby $kind scan skipped: local network permission needed")
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val nsd = appContext.getSystemService(NsdManager::class.java)
        if (nsd == null) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val resolved = ConcurrentHashMap<String, DiscoveredDevice>()
        val closed = AtomicBoolean(false)
        val ioExecutor = Dispatchers.IO.asExecutor()
        val safeExecutor = Executor { runnable ->
            if (!closed.get()) runCatching { ioExecutor.execute(runnable) }
        }
        val api34Callbacks = ConcurrentHashMap<String, Any>()

        fun publish() {
            if (!closed.get()) trySend(resolved.values.sortedBy { it.name.lowercase() })
        }

        val resolveContext = ResolveContext(sought, nsd, safeExecutor, api34Callbacks, resolved, ::publish)

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                Diag.log(TAG, "dewidebug nearby $kind NSD discovery started ($serviceType)")
                publish()
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (closed.get()) return
                val serviceName = serviceInfo.serviceName ?: return
                Diag.log(TAG, "dewidebug nearby $kind NSD found \"$serviceName\"")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    registerInfoApi34(serviceInfo, serviceName, resolveContext)
                } else {
                    resolveContext.sighted[serviceName] = serviceInfo
                    resolveLegacy(serviceInfo, serviceName, resolveContext)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (closed.get()) return
                val serviceName = serviceInfo.serviceName ?: return
                Diag.log(TAG, "dewidebug nearby $kind NSD lost \"$serviceName\"")
                resolved.remove(serviceName)
                resolveContext.sighted.remove(serviceName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    unregisterApi34Callback(nsd, api34Callbacks.remove(serviceName))
                }
                publish()
            }

            override fun onDiscoveryStopped(serviceType: String) {
                Diag.log(TAG, "dewidebug nearby $kind NSD discovery stopped ($serviceType)")
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Diag.warn(TAG, "dewidebug nearby $kind NSD start failed code=$errorCode")
                trySend(emptyList())
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Diag.warn(TAG, "dewidebug nearby $kind NSD stop failed code=$errorCode")
            }
        }

        runCatching {
            nsd.discoverServices(sought.type, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        }.onFailure { err ->
            Diag.warn(TAG, "dewidebug nearby $kind NSD failed to start: ${err.message}", err)
            trySend(emptyList())
        }

        awaitClose {
            closed.set(true)
            resolveContext.sighted.clear()
            runCatching { nsd.stopServiceDiscovery(discoveryListener) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                api34Callbacks.values.forEach { cb -> unregisterApi34Callback(nsd, cb) }
                api34Callbacks.clear()
            }
        }
    }

    private class ResolveContext(
        val sought: Sought,
        val nsd: NsdManager,
        val executor: Executor,
        val callbacks: ConcurrentHashMap<String, Any>,
        val resolved: ConcurrentHashMap<String, DiscoveredDevice>,
        val onChanged: () -> Unit,
    ) {
        val kind: String get() = sought.kind
        val sighted = ConcurrentHashMap<String, NsdServiceInfo>()

        fun stillLooksFor(serviceName: String, serviceInfo: NsdServiceInfo) = sighted[serviceName] === serviceInfo
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun registerInfoApi34(
        serviceInfo: NsdServiceInfo,
        serviceName: String,
        ctx: ResolveContext,
    ) {
        val cb = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                Diag.warn(TAG, "dewidebug nearby ${ctx.kind} info callback failed for \"$serviceName\" code=$errorCode")
            }

            override fun onServiceUpdated(info: NsdServiceInfo) {
                val host = pickBestHost(info.hostAddresses) ?: return
                val device = ctx.sought.read(serviceName, host, info.port, info.attributes)
                if (device != null) {
                    ctx.resolved[serviceName] = device
                } else {
                    ctx.resolved.remove(serviceName)
                }
                ctx.onChanged()
            }

            override fun onServiceLost() {
                ctx.resolved.remove(serviceName)
                ctx.onChanged()
            }

            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        ctx.callbacks.put(serviceName, cb)?.let { old -> unregisterApi34Callback(ctx.nsd, old) }
        runCatching { ctx.nsd.registerServiceInfoCallback(serviceInfo, ctx.executor, cb) }
            .onFailure {
                Diag.warn(TAG, "dewidebug nearby ${ctx.kind} registerServiceInfoCallback failed: ${it.message}")
            }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun unregisterApi34Callback(nsd: NsdManager, callback: Any?) {
        val typed = callback as? NsdManager.ServiceInfoCallback ?: return
        runCatching { nsd.unregisterServiceInfoCallback(typed) }
    }

    @Suppress("DEPRECATION")
    private fun resolveLegacy(
        serviceInfo: NsdServiceInfo,
        serviceName: String,
        ctx: ResolveContext,
        attempt: Int = 1,
    ) {
        if (!ctx.stillLooksFor(serviceName, serviceInfo)) return
        ctx.executor.execute {
            runCatching {
                ctx.nsd.resolveService(
                    serviceInfo,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                            if (errorCode != NsdManager.FAILURE_ALREADY_ACTIVE) {
                                Diag.warn(
                                    TAG,
                                    "dewidebug nearby ${ctx.kind} legacy resolve failed for \"$serviceName\" " +
                                        "code=$errorCode attempts=$attempt",
                                )
                                return
                            }
                            if (attempt == QUICK_ATTEMPTS) {
                                Diag.warn(
                                    TAG,
                                    "dewidebug nearby ${ctx.kind} legacy resolve of \"$serviceName\" waits " +
                                        "for another after $attempt tries, now every ${RESOLVE_SLOWLY_MS}ms",
                                )
                            }
                            main.postDelayed(
                                { resolveLegacy(serviceInfo, serviceName, ctx, attempt + 1) },
                                if (attempt < QUICK_ATTEMPTS) RESOLVE_AGAIN_MS else RESOLVE_SLOWLY_MS,
                            )
                        }

                        override fun onServiceResolved(info: NsdServiceInfo) {
                            if (!ctx.stillLooksFor(serviceName, serviceInfo)) return
                            val host = info.host?.hostAddress ?: return
                            val device = ctx.sought.read(serviceName, host, info.port, info.attributes)
                            if (device != null) {
                                ctx.resolved[serviceName] = device
                                ctx.onChanged()
                            }
                        }
                    },
                )
            }.onFailure {
                Diag.warn(TAG, "dewidebug nearby ${ctx.kind} legacy resolve of \"$serviceName\" did not start", it)
            }
        }
    }

    private fun dlnaFlow(): Flow<List<DiscoveredDevice>> = flow {
        if (needsLocalNetwork(appContext)) {
            Diag.log(TAG, "dewidebug nearby DLNA scan skipped: local network permission needed")
            emit(emptyList())
            return@flow
        }
        emit(emptyList())
        val wifi = appContext.getSystemService(WifiManager::class.java)
        val kept = KeptThroughMisses()
        while (currentCoroutineContext().isActive) {
            val network = WifiLanNetwork.activeWifiNetwork(appContext)
            emit(kept.after(scanDlnaWithLock(wifi), network))
            delay(SSDP_RESCAN_MS)
        }
    }.flowOn(Dispatchers.IO)

    private fun scanDlnaWithLock(wifi: WifiManager?): List<DiscoveredDevice>? {
        val lock = runCatching {
            wifi?.createMulticastLock(MULTICAST_LOCK_TAG)?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.onFailure { err ->
            Diag.warn(TAG, "dewidebug nearby MulticastLock acquire failed: ${err.message}")
        }.getOrNull()
        val wifiIface = WifiLanNetwork.activeWifiInterface(appContext)
        return try {
            runCatching { ssdpScan(wifiIface) }.onFailure { err ->
                Diag.warn(TAG, "dewidebug nearby SSDP scan threw: ${err.message}", err)
            }.getOrNull()
        } finally {
            runCatching {
                if (lock?.isHeld == true) lock.release()
            }
        }
    }

    companion object {
        private const val TAG = "cast-discovery"
        private const val AIRPLAY_SERVICE_TYPE = "_airplay._tcp."
        private const val MULTICAST_LOCK_TAG = "totum-ssdp"
        private const val STOP_TIMEOUT_MS = 3_000L
        private const val SSDP_RESCAN_MS = 6_000L
        private const val RESOLVE_AGAIN_MS = 500L
        private const val RESOLVE_SLOWLY_MS = 5_000L
        private const val QUICK_ATTEMPTS = 20
        private const val CHROMECAST_PORT = 8_009

        private val merges = LogOnChange(TAG)

        internal fun logNearbyMerge(counts: NearbyMergeCounts, changes: LogOnChange = merges) {
            changes.log("merged", counts.line())
        }

        internal fun airPlayDeviceFrom(
            serviceName: String,
            host: String,
            port: Int,
            attributes: Map<String, ByteArray?>,
        ): DiscoveredDevice? {
            val txt = attributes.mapKeys { it.key.lowercase() }
                .mapValues { (_, bytes) -> bytes?.toString(Charsets.UTF_8)?.trim() }
            val features = txt["features"]
            if (AirPlayFeatures.takesVideo(features) == false) {
                Diag.log(
                    TAG,
                    "dewidebug nearby AirPlay skipped audio-only receiver \"$serviceName\" " +
                        "(host=$host features=${features ?: "?"})",
                )
                return null
            }
            val model = txt["model"]
            val deviceId = txt["deviceid"]
            val flags = txt["flags"]
            val needsPin = AirPlayFeatures.requiresPairing(flags)
            val id = "airplay-${deviceId?.takeIf { it.isNotBlank() } ?: "$host:$port"}"
            Diag.log(
                TAG,
                "dewidebug nearby AirPlay resolved \"$serviceName\" host=$host:$port model=${model ?: "?"} " +
                    "route=${AirPlayFeatures.routeName(features)} requiresPairing=$needsPin",
            )
            return DiscoveredDevice(
                id = id,
                name = serviceName,
                host = host,
                port = port,
                protocol = DiscoveredProtocol.AIRPLAY,
                model = model,
                features = features,
                deviceId = deviceId,
                requiresPairing = needsPin,
            )
        }

        internal fun totumTvFrom(
            serviceName: String,
            host: String,
            port: Int,
            attributes: Map<String, ByteArray?>,
        ): DiscoveredDevice? {
            val tvId = attributes["id"]?.toString(Charsets.UTF_8)?.trim()?.takeIf { it.isNotEmpty() }
            Diag.log(TAG, "dewidebug nearby Totum TV resolved \"$serviceName\" host=$host:$port id=${tvId ?: "none"}")
            if (tvId == null) return null
            return DiscoveredDevice(
                id = "totum-tv-$tvId",
                name = serviceName,
                host = host,
                port = port,
                protocol = DiscoveredProtocol.TOTUM_TV,
                deviceId = tvId,
                requiresPairing = true,
            )
        }

        internal fun pickBestHost(addresses: List<InetAddress>): String? {
            val ipv4 = addresses.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            return (ipv4 ?: addresses.firstOrNull { !it.isLoopbackAddress })?.hostAddress
        }

        @Suppress("DEPRECATION")
        private fun MediaRouter.RouteInfo.toChromecastDevice(): DiscoveredDevice {
            val castDevice = runCatching { CastDevice.getFromBundle(extras) }.getOrNull()
            val host = castDevice?.inetAddress?.hostAddress.orEmpty()
            val model = castDevice?.modelName
            return DiscoveredDevice(
                id = "chromecast-$id",
                name = name,
                host = host,
                port = CHROMECAST_PORT,
                protocol = DiscoveredProtocol.CHROMECAST,
                model = model,
                routeId = id,
            )
        }
    }
}
