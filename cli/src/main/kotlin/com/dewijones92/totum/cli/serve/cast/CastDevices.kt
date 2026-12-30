package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.LogOnChange
import com.dewijones92.totum.cli.serve.targets.FoundTarget
import com.dewijones92.totum.cli.serve.targets.TargetKit
import com.dewijones92.totum.cli.serve.targets.TargetSource
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.CastTrack
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.OriginalFirst
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import java.io.File
import java.net.URI

private const val CHROMECAST_PORT = 8009
private const val AIRPLAY_PORT = 7000

internal enum class CastProtocol(val word: String, val port: Int?) {
    CHROMECAST("chromecast", CHROMECAST_PORT),
    AIRPLAY("airplay", AIRPLAY_PORT),
    KODI("kodi", null),
    DLNA("dlna", null),
    ;

    companion object {
        val DEFAULT_ORDER = listOf(CHROMECAST, AIRPLAY, KODI, DLNA)

        fun named(word: String): CastProtocol? = entries.firstOrNull { it.word == word.trim().lowercase() }
    }
}

internal fun castIdOf(name: String): String = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

internal class KnownDevice(
    val name: String,
    val id: String,
    val addresses: Map<CastProtocol, KnownCasts>,
    val first: CastProtocol?,
) {
    val order: List<CastProtocol>
        get() = (listOfNotNull(first) + CastProtocol.DEFAULT_ORDER).distinct().filter { it in addresses }

    val mac: String? get() = addresses.values.firstNotNullOfOrNull { it.mac }

    val host: String get() = hostOf(addresses.values.first().host)

    val kind: TargetKind
        get() = if (name.contains("chromecast", ignoreCase = true)) TargetKind.CHROMECAST else TargetKind.TV

    fun describe(): String = order.joinToString("+") { it.word } +
        (mac?.let { " (wake $it)" } ?: "")
}

private fun uriOf(address: String): URI? =
    runCatching { URI(if (address.contains("://")) address else "http://$address") }.getOrNull()

internal fun hostOf(address: String): String = uriOf(address)?.host ?: address

internal fun portOf(address: String): Int? = uriOf(address)?.port?.takeIf { it > 0 }

internal fun knownDevicesFrom(
    chromecast: List<KnownCasts>,
    airplay: List<KnownCasts>,
    dlna: List<KnownCasts>,
    firstSpec: String? = null,
    kodi: List<KnownCasts> = emptyList(),
): List<KnownDevice> {
    val first = firstSpec.orEmpty().split(';').mapNotNull { pair ->
        val parts = pair.split('=', limit = 2)
        val protocol = parts.getOrNull(1)?.let(CastProtocol::named)
        if (parts.first().isBlank() || protocol == null) null else castIdOf(parts.first()) to protocol
    }.toMap()
    val byId = linkedMapOf<String, Pair<String, MutableMap<CastProtocol, KnownCasts>>>()
    listOf(
        CastProtocol.CHROMECAST to chromecast,
        CastProtocol.AIRPLAY to airplay,
        CastProtocol.KODI to kodi,
        CastProtocol.DLNA to dlna,
    )
        .forEach { (protocol, entries) ->
            entries.forEach { entry ->
                val id = castIdOf(entry.name)
                byId.getOrPut(id) { entry.name to linkedMapOf() }.second[protocol] = entry
            }
        }
    return byId.map { (id, named) -> KnownDevice(named.first, id, named.second, first[id]) }
}

internal class FirstReachableControl(
    private val label: String,
    private val controls: List<Pair<CastProtocol, CastControl>>,
) : CastControl {

    @Volatile private var active = controls.first()

    private val current: CastControl get() = active.second

    private var endedHandler: (failed: Boolean) -> Unit = {}
    private var lostHandler: (reason: String) -> Unit = {}
    private var seekRefusedHandler: (positionMs: Long, why: String) -> Unit = { _, _ -> }
    private var playsNowHandler: (playing: Boolean) -> Unit = {}
    private var startMissedHandler: (wantedMs: Long) -> Unit = {}
    private var tracksHandler: () -> Unit = {}

    init {
        controls.forEach { (_, control) ->
            control.onEnded = { failed -> if (control === current) endedHandler(failed) }
            control.onLost = { reason -> if (control === current) lostHandler(reason) }
            control.onSeekRefused = { positionMs, why -> if (control === current) seekRefusedHandler(positionMs, why) }
            control.onPlaysNow = { playing -> if (control === current) playsNowHandler(playing) }
            control.onStartMissed = { wantedMs -> if (control === current) startMissedHandler(wantedMs) }
            control.onTracks = { if (control === current) tracksHandler() }
        }
    }

    override var onSeekRefused: (positionMs: Long, why: String) -> Unit
        get() = seekRefusedHandler
        set(value) {
            seekRefusedHandler = value
        }

    override var onPlaysNow: (playing: Boolean) -> Unit
        get() = playsNowHandler
        set(value) {
            playsNowHandler = value
        }

    override var onStartMissed: (wantedMs: Long) -> Unit
        get() = startMissedHandler
        set(value) {
            startMissedHandler = value
        }

    override var onTracks: () -> Unit
        get() = tracksHandler
        set(value) {
            tracksHandler = value
        }

    override var onEnded: (failed: Boolean) -> Unit
        get() = endedHandler
        set(value) {
            endedHandler = value
        }

    override var onLost: (reason: String) -> Unit
        get() = lostHandler
        set(value) {
            lostHandler = value
        }

    override val way: SendWay get() = current.way
    override val format: CastFormat get() = current.format
    override val showsPictures: Boolean get() = current.showsPictures
    override val listsCaptions: Boolean get() = current.listsCaptions
    override val captionTracks: List<CastTrack> get() = current.captionTracks
    override val activeCaption: Int? get() = current.activeCaption
    override val takesNone: NoOriginal? get() = current.takesNone
    override val showsStills: Boolean get() = current.showsStills
    override val keepsAddressesPrivate: Boolean get() = current.keepsAddressesPrivate
    override val model: String? get() = current.model
    override val screen: CastScreen? get() = current.screen

    override suspend fun reachable(): Boolean {
        val tried = mutableListOf<String>()
        for (candidate in listOf(active) + controls.filter { it !== active }) {
            if (candidate.second.reachable()) {
                if (candidate !== active) {
                    Diag.log(
                        "cast-target",
                        "$label: now driven over ${candidate.first.word}, not ${active.first.word} " +
                            "(unreachable: ${tried.joinToString().ifEmpty { "none" }})",
                    )
                    current.stop()
                    active = candidate
                }
                Diag.log("cast-target", "$label: driven over ${active.first.word} (tried ${tried.size} before it)")
                return true
            }
            tried += candidate.first.word
        }
        Diag.warn("cast-target", "$label: no protocol answered (tried ${tried.joinToString()})")
        return false
    }

    override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) =
        current.load(url, contentType, title, startAtMs, picture)

    override fun load(what: CastLoad) = current.load(what)

    override fun takes(file: FileKind): TakesFile = current.takes(file)

    override fun hears(sound: String): Takes = current.hears(sound)

    override val saysItTakes: String? get() = current.saysItTakes

    override val whyFailed: WhyItFailed? get() = current.whyFailed

    override fun captions(trackId: Int?) = current.captions(trackId)

    override fun pause(paused: Boolean) = current.pause(paused)

    override fun seek(positionMs: Long) = current.seek(positionMs)

    override fun volume(percent: Int) = current.volume(percent)

    override fun volumeRefusal(): String? = current.volumeRefusal()

    override val whyUnreachable: String? get() = controls.firstNotNullOfOrNull { it.second.whyUnreachable }

    override fun volumePercent(): Int? = current.volumePercent()

    override fun stop() = current.stop()

    override fun release() = current.release()

    override fun reading(): CastReading? = current.reading()
}

internal class CastPlaces(
    val handbackDir: File?,
    val airplayDir: File?,
    val airplayHelper: String = System.getenv("TOTUM_AIRPLAY_HELPER") ?: "/opt/totum/airplay_helper.py",
    val kodiCredentials: File? = null,
    val kodiDash: Boolean = false,
) {
    fun credentialsOf(id: String): File? = airplayDir?.let { File(it, "airplay-$id.json") }
}

internal class CastDeviceSource(
    private val devices: List<KnownDevice>,
    private val streams: PiStreams,
    extraBroadcasts: List<String> = emptyList(),
    private val places: CastPlaces = CastPlaces(null, null),
    powerConfig: PowerConfig = PowerConfig(),
) : TargetSource {

    private val powers = DevicePowers(devices, powerConfig, extraBroadcasts)
    private val changes = LogOnChange("cast-target")

    override suspend fun find(fresh: Boolean): List<FoundTarget> = devices.map { device ->
        FoundTarget(Target(device.id, device.name, device.kind, host = device.host)) {
            val controls = device.order.map { protocol -> protocol to controlFor(device, protocol) }
            val reached = controls.singleOrNull()?.second ?: FirstReachableControl(device.name, controls)
            val control = OriginalFirst(device.name, reached)
            val power = powers.powerFor(device)
            TargetKit(ChromecastPlayer(device.name, control, streams, power), CastLink(device.host, control, power))
        }
    }.also {
        changes.log(
            "configured",
            "configured ${it.size} cast target(s): " + devices.joinToString { device ->
                "${device.name}=${device.describe()} over ${device.order.first().word} first"
            },
        )
    }

    internal fun controlFor(device: KnownDevice, protocol: CastProtocol): CastControl {
        val address = device.addresses.getValue(protocol).host
        return when (protocol) {
            CastProtocol.CHROMECAST -> PyCastControl(
                address,
                device.name,
                stateFile = places.handbackDir?.let { File(it.apply { mkdirs() }, "handback-${device.id}.json") },
            )
            CastProtocol.AIRPLAY -> PyCastControl(
                address,
                device.name,
                helper = places.airplayHelper,
                stateFile = places.credentialsOf(device.id)?.also { it.parentFile?.mkdirs() },
                format = CastFormat.HLS,
                kind = "AirPlay",
                keepsAddressesPrivate = true,
            )
            CastProtocol.KODI -> KodiControl(
                address,
                device.name,
                JdkKodiRpc(kodiEndpoint(address), KodiCredentials.fromFile(places.kodiCredentials)),
                dashWhenAble = places.kodiDash,
            )
            CastProtocol.DLNA -> DlnaControl(address, device.name)
        }
    }
}
