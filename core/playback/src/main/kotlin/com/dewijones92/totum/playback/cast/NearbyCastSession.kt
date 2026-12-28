package com.dewijones92.totum.playback.cast

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.playback.cast.airplay.AirPlayControl
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.control.JdkUpnpHttp
import com.dewijones92.totum.playback.cast.control.OriginalFirst
import com.dewijones92.totum.playback.cast.control.SoundSent
import com.dewijones92.totum.playback.cast.control.UpnpHttp
import com.dewijones92.totum.playback.cast.control.startedFromTheBeginning
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File

/**
 * Owns direct-from-phone DLNA and AirPlay sessions inside `PlaybackService`, modeled on [PcScreens].
 *
 * All heavy control I/O (`reachable`, `load`, `pause`, `seek`, `volume`, `stop`) runs off the main
 * thread while Media3 session switches stay strictly on the main looper.
 */
@UnstableApi
internal class NearbyCastSession(
    private val streams: CastStreams,
    private val status: CastStatus,
    private val session: ScreenSession,
    private val totumTv: (DiscoveredDevice) -> CastControl? = { null },
    private val upnpHttp: (timeoutMs: Int?) -> UpnpHttp = { ms ->
        if (ms == null) JdkUpnpHttp() else JdkUpnpHttp(ms)
    },
) {
    private val main = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activeDevice: DiscoveredDevice? = null

    @Volatile
    private var preferredSubtitleLanguage: String? = null

    private val attempts = ConnectAttempts(ioScope) { action -> main.post(action) }

    private val controlPlayer = CastControlPlayer(
        urlFor = { item, control ->
            val model = control.model ?: activeDevice?.model
            streams.urlForNearby(
                item = item,
                model = model,
                format = control.format,
                takes = control,
                onlyFromThePhone = control.playsOnlyFromThePhone,
                to = activeDevice?.id.takeUnless { control.isAnOlderTotumTv },
                subtitleLanguage = preferredSubtitleLanguage,
            )
        },
        onLost = { reason -> handleConnectionLost(reason) },
        onVolumeChanged = { percent -> status.nearbyVolume(percent) },
        onStoppedThere = { stopped -> status.nearbyProblem(if (stopped) stoppedThere() else null) },
        onRefused = status::nearbyRefused,
        onStartMissed = { mediaId, wantedMs -> status.nearbyProblem(startMissed(mediaId, wantedMs)) },
        sendings = status::sendings,
        endsAtMs = { mediaId -> streams.timelineFor(mediaId)?.endTvUs?.div(MICROS_PER_MS) },
        onSubtitleLanguageChanged = ::subtitlesChanged,
        onPhotoFailed = { status.nearbyProblem("🖼️ ${activeDevice?.name ?: "The TV"} did not show the photo.") },
    )

    val player: TimeMappedCastPlayer = TimeMappedCastPlayer(controlPlayer, streams::timelineFor)

    init {
        status.onFileGone = controlPlayer::fileGone
    }

    fun connect(device: DiscoveredDevice, credentials: HapCredentials?, requestItemIfIdle: Boolean = true) {
        Diag.log(
            TAG,
            "dewidebug nearby connect requested: name=\"${device.name}\" protocol=${device.protocol} " +
                "host=${device.host}:${device.port} model=${device.model ?: "?"} " +
                "hasCreds=${credentials != null} requestItemIfIdle=$requestItemIfIdle",
        )
        attempts.abandon("\"${device.name}\" was chosen")
        status.nearbyProblem(null)
        val control = defaultControlFor(device, credentials, upnpHttp, totumTv)?.let { OriginalFirst(device.name, it) }
        if (control == null) {
            val problem = "❌ ${device.name}: unsupported or incomplete ${device.protocol.name} target"
            Diag.warn(TAG, "dewidebug nearby connect aborted: $problem")
            status.nearbyMissed(device.id, problem)
            return
        }
        status.connecting(device.receiver())
        attempts.begin(
            device.name,
            control,
            onReached = { activate(device, control, requestItemIfIdle) },
            onFailed = { why -> status.nearbyMissed(device.id, "❌ ${device.name}: $why") },
        )
    }

    fun abandonConnect(why: String) = attempts.abandon(why)

    private fun activate(device: DiscoveredDevice, control: CastControl, requestItemIfIdle: Boolean) {
        if (session.current() === player && activeDevice != null) {
            Diag.log(
                TAG,
                "dewidebug nearby switching from \"${activeDevice?.name}\" (${activeDevice?.protocol}) to " +
                    "\"${device.name}\" (${device.protocol})",
            )
            session.switchTo(session.phone)
        }
        activeDevice = device
        controlPlayer.attach(control)
        val model = control.model ?: device.model
        val vol = if (control.volumeRefusal() == null) control.volumePercent() else null
        val screen = control.screen
        val tv = CastTv(device.name, screen ?: CastScreen.of(model), control.showsPictures)
        status.connected(tv, device.receiver(model, screen))
        status.nearby(deviceName = device.name, problem = null, volumePercent = vol, deviceId = device.id)
        val hadItem = session.hasItem()
        Diag.log(
            TAG,
            "dewidebug nearby connected to \"${device.name}\" (${device.protocol}) model=${model ?: "?"} " +
                "showsPictures=${control.showsPictures} volume=$vol " +
                "hadItem=$hadItem requestItemIfIdle=$requestItemIfIdle",
        )
        if (!requestItemIfIdle) {
            controlPlayer.whileAnotherFollows { session.switchTo(player) }
            return
        }
        session.switchTo(player)
        if (!hadItem) session.wantsAnItem()
    }

    private fun startMissed(mediaId: String, wantedMs: Long): String {
        val sourceMs = streams.timelineFor(mediaId)?.takeIf { it.cutsSilences }
            ?.sourceFor(wantedMs * MICROS_PER_MS)?.div(MICROS_PER_MS)
        return startedFromTheBeginning(activeDevice?.name ?: "The TV", sourceMs ?: wantedMs)
    }

    private fun stoppedThere(): String =
        "⏹️ It stopped on ${activeDevice?.name ?: "the TV"}. Press play to go on from there."

    fun disconnect(reason: String = "user disconnected") {
        attempts.abandon(reason)
        val disconnectOnMain = {
            val name = activeDevice?.name
            activeDevice = null
            Diag.log(TAG, "dewidebug nearby disconnect from \"${name ?: "none"}\": $reason")
            controlPlayer.detach(stopAndRelease = true)
            status.nearby(deviceName = null, problem = null, volumePercent = null)
            if (session.current() === player) {
                status.connected(null)
                session.switchTo(session.phone)
                streams.stopAll()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) disconnectOnMain() else main.post(disconnectOnMain)
    }

    fun onSwitchedAway() {
        if (activeDevice == null) return
        val name = activeDevice?.name
        activeDevice = null
        attempts.abandon("another player took over")
        Diag.log(TAG, "dewidebug nearby detached because another player took over (was \"$name\")")
        controlPlayer.detach(stopAndRelease = true)
        status.nearby(deviceName = null, problem = null, volumePercent = null)
    }

    fun setVolume(percent: Int) {
        controlPlayer.setVolume(percent)
    }

    private fun chooseSound(name: String?) {
        val device = activeDevice
        val choice = SoundSent.entries.firstOrNull { it.name == name }
        if (device == null || choice == null) {
            Diag.warn(TAG, "dewidebug nearby sound choice $name ignored: ${device?.name ?: "no device"}")
            return
        }
        streams.chooseSound(device.id, choice)
        controlPlayer.sendAgain()
    }

    fun isOn(deviceId: String?): Boolean = deviceId != null && activeDevice?.id == deviceId

    fun showPhoto(path: String?, title: String) {
        val device = activeDevice ?: return
        val photo = path?.takeIf { it.isNotBlank() }?.let(::File)
        Diag.log(TAG, "dewidebug nearby photo ${photo?.name ?: "without a file"} goes to \"${device.name}\"")
        if (photo != null) {
            controlPlayer.showInstead(photo.name) { control -> streams.still(photo, title, control, device.id) }
        }
    }

    fun clearPhoto() = controlPlayer.clearWhatIsShownInstead()

    private fun subtitlesChanged(language: String?) {
        if (language == preferredSubtitleLanguage) return
        preferredSubtitleLanguage = language
        val now = player.currentMediaItem?.mediaId ?: return
        val again = streams.hasSubtitlesBeside(now)
        Diag.log(TAG, "dewidebug $now: subtitles ${language ?: "off"}; the film is sent again for it=$again")
        if (again) controlPlayer.sendAgain()
    }

    fun phoneFellBehind(mediaId: String) {
        val now = player.currentMediaItem?.mediaId
        Diag.log(TAG, "dewidebug $mediaId: this phone fell behind; sent again=${now == mediaId}")
        if (now == mediaId) controlPlayer.sendAgain()
    }

    fun handleCommand(action: String, args: Bundle): Boolean = when (action) {
        ACTION_NEARBY_CONNECT -> {
            val device = NearbyCommandWire.deviceFrom(args)
            val creds = args.getString(EXTRA_NEARBY_CREDENTIALS)?.let(HapCredentials::parse)
            val requestItem = args.getBoolean(EXTRA_NEARBY_REQUEST_ITEM, true)
            if (device == null) {
                Diag.warn(TAG, "dewidebug nearby connect command missing device fields; ignored")
            } else {
                connect(device, creds, requestItem)
            }
            true
        }
        ACTION_NEARBY_DISCONNECT -> {
            disconnect("requested by app")
            true
        }
        ACTION_NEARBY_ABANDON -> {
            abandonConnect(args.getString(EXTRA_NEARBY_WHY) ?: "requested by app")
            true
        }
        ACTION_NEARBY_VOLUME -> {
            val percent = args.getInt(EXTRA_NEARBY_VOLUME_PERCENT, -1)
            if (percent >= 0) setVolume(percent)
            true
        }
        ACTION_NEARBY_SOUND -> {
            chooseSound(args.getString(EXTRA_NEARBY_SOUND_CHOICE))
            true
        }
        else -> false
    }

    fun release() {
        attempts.abandon("the playback service is closing")
        ioScope.cancel()
        player.stopWatching()
        controlPlayer.shutdown()
    }

    private fun handleConnectionLost(reason: String) {
        val name = activeDevice?.name
        activeDevice = null
        Diag.warn(TAG, "dewidebug nearby connection lost on \"${name ?: "unknown"}\": $reason")
        status.nearby(
            deviceName = null,
            problem = "⚠️ ${name ?: "Device"} disconnected: $reason",
            volumePercent = null,
        )
        if (session.current() === player) {
            status.connected(null)
            session.switchTo(session.phone)
            streams.stopAll()
        }
    }

    companion object {
        private const val TAG = "nearby-cast"
        private const val MICROS_PER_MS = 1_000L

        const val ACTION_NEARBY_CONNECT: String = "com.dewijones92.totum.NEARBY_CONNECT"
        const val ACTION_NEARBY_DISCONNECT: String = "com.dewijones92.totum.NEARBY_DISCONNECT"
        const val ACTION_NEARBY_ABANDON: String = "com.dewijones92.totum.NEARBY_ABANDON"
        const val ACTION_NEARBY_VOLUME: String = "com.dewijones92.totum.NEARBY_VOLUME"
        const val ACTION_NEARBY_SOUND: String = "com.dewijones92.totum.NEARBY_SOUND"
        const val EXTRA_NEARBY_SOUND_CHOICE: String = "nearby_sound_choice"
        const val EXTRA_NEARBY_CREDENTIALS: String = "nearby_credentials"
        const val EXTRA_NEARBY_REQUEST_ITEM: String = "nearby_request_item"
        const val EXTRA_NEARBY_WHY: String = "nearby_why"
        const val EXTRA_NEARBY_VOLUME_PERCENT: String = "nearby_volume_percent"

        internal fun defaultControlFor(
            device: DiscoveredDevice,
            credentials: HapCredentials?,
            upnpHttp: (timeoutMs: Int?) -> UpnpHttp = { ms ->
                if (ms == null) JdkUpnpHttp() else JdkUpnpHttp(ms)
            },
            totumTv: (DiscoveredDevice) -> CastControl? = { null },
        ): CastControl? =
            when (device.protocol) {
                DiscoveredProtocol.TOTUM_TV -> totumTv(device)
                DiscoveredProtocol.DLNA -> {
                    val descUrl = device.descriptionUrl?.takeIf { it.isNotBlank() } ?: return null
                    DlnaControl(
                        descriptionUrl = descUrl,
                        label = device.name,
                        http = upnpHttp(null),
                        loadHttp = upnpHttp(DlnaControl.LOAD_TIMEOUT_MS),
                    )
                }
                DiscoveredProtocol.AIRPLAY -> {
                    AirPlayControl(
                        host = device.host,
                        label = device.name,
                        port = device.port,
                        features = device.features,
                        deviceId = device.deviceId.orEmpty(),
                        modelName = device.model,
                        credentialsProvider = { credentials },
                    )
                }
                DiscoveredProtocol.CHROMECAST -> null
            }
    }
}

/** One that does not say what it plays. It is sent our pieces only, and nothing is remembered against it. */
private val CastControl.isAnOlderTotumTv: Boolean get() = way == SendWay.TOTUM_TV && canPlay == null

internal object NearbyCommandWire {
    private const val KEY_ID = "nearby_id"
    private const val KEY_NAME = "nearby_name"
    private const val KEY_HOST = "nearby_host"
    private const val KEY_PORT = "nearby_port"
    private const val KEY_PROTOCOL = "nearby_protocol"
    private const val KEY_MODEL = "nearby_model"
    private const val KEY_DESC_URL = "nearby_desc_url"
    private const val KEY_FEATURES = "nearby_features"
    private const val KEY_DEVICE_ID = "nearby_device_id"
    private const val KEY_REQUIRES_PAIRING = "nearby_requires_pairing"
    private const val KEY_ROUTE_ID = "nearby_route_id"

    @OptIn(UnstableApi::class)
    fun toBundle(
        device: DiscoveredDevice,
        credentials: HapCredentials?,
        requestItemIfIdle: Boolean = true,
    ): Bundle = Bundle().apply {
        putString(KEY_ID, device.id)
        putString(KEY_NAME, device.name)
        putString(KEY_HOST, device.host)
        putInt(KEY_PORT, device.port)
        putString(KEY_PROTOCOL, device.protocol.name)
        device.model?.let { putString(KEY_MODEL, it) }
        device.descriptionUrl?.let { putString(KEY_DESC_URL, it) }
        device.features?.let { putString(KEY_FEATURES, it) }
        device.deviceId?.let { putString(KEY_DEVICE_ID, it) }
        putBoolean(KEY_REQUIRES_PAIRING, device.requiresPairing)
        device.routeId?.let { putString(KEY_ROUTE_ID, it) }
        credentials?.let { putString(NearbyCastSession.EXTRA_NEARBY_CREDENTIALS, it.toWireString()) }
        putBoolean(NearbyCastSession.EXTRA_NEARBY_REQUEST_ITEM, requestItemIfIdle)
    }

    fun deviceFrom(args: Bundle): DiscoveredDevice? {
        val id = args.getString(KEY_ID)?.takeIf { it.isNotBlank() } ?: return null
        val name = args.getString(KEY_NAME)?.takeIf { it.isNotBlank() } ?: return null
        val host = args.getString(KEY_HOST).orEmpty()
        val port = args.getInt(KEY_PORT, 0)
        val protocol = args.getString(KEY_PROTOCOL)
            ?.let { raw -> DiscoveredProtocol.entries.firstOrNull { it.name == raw } }
            ?: return null
        return DiscoveredDevice(
            id = id,
            name = name,
            host = host,
            port = port,
            protocol = protocol,
            model = args.getString(KEY_MODEL),
            descriptionUrl = args.getString(KEY_DESC_URL),
            features = args.getString(KEY_FEATURES),
            deviceId = args.getString(KEY_DEVICE_ID),
            requiresPairing = args.getBoolean(KEY_REQUIRES_PAIRING, false),
            routeId = args.getString(KEY_ROUTE_ID),
        )
    }
}
