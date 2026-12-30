package com.dewijones92.totum.playback.cast.airplay

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import com.dewijones92.totum.playback.cast.control.notReached
import com.dewijones92.totum.playback.cast.discovery.AirPlayFeatures
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

@Suppress("MagicNumber")
internal object AirPlayProtocol {
    const val REMOTE_CONTROL_STREAM_TYPE = 130
    const val VIDEO_CONTROL_TYPE = 1
    const val VIDEO_CLIENT_TYPE_UUID = "A6B27562-B43A-4F2D-B75F-82391E250194"
    const val MS_PER_SECOND = 1_000.0
    const val NS_PER_MS = 1_000_000L
    const val NS_TIMESCALE = 1_000_000_000L
    const val MS_TIMESCALE = 1_000L
    const val NTP_EPOCH_OFFSET_S = 2_208_988_800L
    const val NTP_PACKET_SIZE = 32
    const val NTP_FRAC_SCALE = 4_294_967_296.0
    const val BINARY_PLIST_MIME = "application/x-apple-binary-plist"
    const val RTSP_USER_AGENT = "AirPlay/550.10"

    val INVALID_TIME: Map<String, Any> = mapOf("flags" to 0, "value" to 0, "epoch" to 0, "timescale" to 0)

    fun cmTimeSeconds(value: Any?): Double? = when (value) {
        is Boolean, null -> null
        is Number -> value.toDouble()
        is Map<*, *> -> {
            val raw = (value["value"] as? Number)?.toDouble()
            val timescale = (value["timescale"] as? Number)?.toDouble()
            val flags = (value["flags"] as? Number)?.toInt() ?: 1
            if (isValidCmTime(raw, timescale, flags)) raw!! / timescale!! else null
        }
        else -> null
    }

    private fun isValidCmTime(raw: Double?, timescale: Double?, flags: Int): Boolean {
        val hasNumbers = raw != null && timescale != null && timescale > 0.0
        return hasNumbers && (flags and 1) != 0
    }

    fun cmTimeMs(positionMs: Long): Map<String, Any> = mapOf(
        "flags" to 1,
        "value" to positionMs.coerceAtLeast(0L),
        "epoch" to 0,
        "timescale" to MS_TIMESCALE,
    )

    fun queueItem(url: String, startAtMs: Long, itemUuid: String): Map<String, Any> {
        val item = linkedMapOf<String, Any>(
            "uuid" to itemUuid,
            "Content-Location" to url,
            "playbackRestrictions" to 0,
            "referenceRestrictions" to 3,
            "supportsIntegratedTimeline" to false,
            "allowedCommonMediaClientDataKeys" to 0,
            "snapTimeToPausePlayback" to false,
            "clientBundleID" to "com.dewijones92.totum",
        )
        val start = mapOf(
            "flags" to 1,
            "value" to startAtMs.coerceAtLeast(0L) * NS_PER_MS,
            "epoch" to 0,
            "timescale" to NS_TIMESCALE,
        )
        val path = runCatching { URI(url).path.orEmpty().lowercase(Locale.US) }.getOrDefault("")
        if (path.endsWith(".m3u8") || path.endsWith(".m3u")) {
            item["mediaType"] = "streaming"
            item["timeToPausePlayback"] = INVALID_TIME
            item["timeToPauseBuffering"] = INVALID_TIME
            if (startAtMs > 0L) item["Start-Position"] = start
        } else {
            item["mediaType"] = "file"
            item["Start-Position"] = start
        }
        return item
    }

    fun setupBaseBody(sessionUuid: String, timingPort: Int): Map<String, Any> = linkedMapOf(
        "deviceID" to "AA:BB:CC:DD:EE:FF",
        "sessionUUID" to sessionUuid,
        "timingPort" to timingPort,
        "timingProtocol" to "NTP",
        "isMultiSelectAirPlay" to true,
        "groupContainsGroupLeader" to false,
        "macAddress" to "AA:BB:CC:DD:EE:FF",
        "model" to "iPhone14,3",
        "name" to "Totum",
        "osBuildVersion" to "20F66",
        "osName" to "iPhone OS",
        "osVersion" to "16.5",
        "senderSupportsRelay" to false,
        "sourceVersion" to "690.7.1",
        "statsCollectionEnabled" to false,
    )

    fun wrapCommand(command: Map<String, Any>): ByteArray =
        Bplist.encode(mapOf("params" to mapOf("data" to Bplist.encode(command))))

    fun featuresFromInfo(raw: Any?): String? = when (raw) {
        is String -> raw
        is Number -> {
            val bits = raw.toLong()
            val low = bits and 0xFFFF_FFFFL
            val high = bits ushr 32
            "0x${low.toString(16)},0x${high.toString(16)}"
        }
        else -> null
    }
}

internal class AirPlayV2State {
    var itemUuid: String? = null
    var positionMs: Long = 0L
        private set
    private var placeIsOurGuess = false
    var durationMs: Long? = null
    var rate: Double = 0.0
    var bufferEmpty: Boolean = false

    val paused: Boolean get() = rate <= 0.0 && durationMs != null && !bufferEmpty

    fun reading(atMs: Long): CastReading =
        CastReading(positionMs, durationMs, rate > 0.0, atMs, paused, isOwnGuess = placeIsOurGuess)

    fun askedFor(placeMs: Long) {
        positionMs = placeMs
        placeIsOurGuess = true
    }

    private fun told(place: Any?) {
        val seconds = AirPlayProtocol.cmTimeSeconds(place) ?: return
        positionMs = (seconds * AirPlayProtocol.MS_PER_SECOND).toLong()
        placeIsOurGuess = false
    }

    fun reset(initialItemUuid: String? = null) {
        itemUuid = initialItemUuid
        positionMs = 0L
        placeIsOurGuess = false
        durationMs = null
        rate = 0.0
        bufferEmpty = false
    }

    enum class Outcome { NONE, INFO, ENDED, FAILED }

    fun apply(command: Map<*, *>): Outcome {
        captureUuid(command)
        val kind = command["type"] as? String ?: return Outcome.NONE
        val name = command["name"] as? String
        return when (kind) {
            "notification" -> applyNotification(name)
            "playbackInfo" -> applyPlaybackInfo(command)
            "playbackState" -> applyPlaybackState(command, name)
            "seek" -> applySeekResponse(command)
            else -> Outcome.NONE
        }
    }

    private fun captureUuid(command: Map<*, *>) {
        for (key in listOf("itemCurrent", "item")) {
            val holder = command[key] as? Map<*, *>
            val uuid = holder?.get("uuid") as? String
            if (!uuid.isNullOrEmpty()) itemUuid = uuid
        }
    }

    private fun applyNotification(name: String?): Outcome = when (name) {
        "itemPlayedToEnd" -> Outcome.ENDED
        "itemFailedToPlayToEnd" -> Outcome.FAILED
        else -> Outcome.NONE
    }

    private fun applyPlaybackInfo(command: Map<*, *>): Outcome {
        val info = command["info"] as? Map<*, *> ?: return Outcome.NONE
        mergeInfo(info)
        return Outcome.INFO
    }

    private fun applySeekResponse(command: Map<*, *>): Outcome {
        if (command["kind"] != "response") return Outcome.NONE
        told(command["position"])
        return Outcome.INFO
    }

    private fun applyPlaybackState(command: Map<*, *>, name: String?): Outcome {
        (command["params"] as? Map<*, *>)?.let(::mergeInfo)
        return when (name) {
            "stopped" -> Outcome.ENDED
            "paused" -> {
                rate = 0.0
                Outcome.INFO
            }
            "playing" -> {
                if (rate <= 0.0) rate = 1.0
                Outcome.INFO
            }
            "loading" -> {
                durationMs = null
                Outcome.INFO
            }
            else -> Outcome.NONE
        }
    }

    private fun mergeInfo(payload: Map<*, *>) {
        val holder = payload["item"] as? Map<*, *>
        val uuid = holder?.get("uuid") as? String
        if (!uuid.isNullOrEmpty()) itemUuid = uuid
        val stateName = payload["playbackState"] as? String
        val ready = payload["readyToPlay"] as? Boolean
        told(payload["position"])
        val dur = AirPlayProtocol.cmTimeSeconds(payload["duration"])
        if (ready == false || stateName == "loading") {
            durationMs = null
        } else if (dur != null) {
            durationMs = (dur * AirPlayProtocol.MS_PER_SECOND).toLong()
        }
        (payload["playbackBufferEmpty"] as? Boolean)?.let { bufferEmpty = it }
        val r = (payload["rate"] as? Number)?.toDouble()
        if (stateName == "paused") {
            rate = 0.0
        } else if (r != null) {
            rate = r
        }
    }
}

internal class NtpTimingServer : AutoCloseable {
    private val socket = DatagramSocket(0)
    private val closed = AtomicBoolean(false)

    val port: Int get() = socket.localPort

    fun start() {
        thread(name = "airplay-ntp-$port", isDaemon = true) {
            val buf = ByteArray(AirPlayProtocol.NTP_PACKET_SIZE)
            while (!closed.get()) {
                val packet = receiveOrNull(buf) ?: break
                if (packet.length >= AirPlayProtocol.NTP_PACKET_SIZE) {
                    val reply = buildReply(packet.data)
                    runCatching {
                        socket.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
                    }
                }
            }
        }
    }

    private fun receiveOrNull(buf: ByteArray): DatagramPacket? = try {
        DatagramPacket(buf, buf.size).also { socket.receive(it) }
    } catch (_: IOException) {
        null
    }

    @Suppress("MagicNumber")
    private fun buildReply(request: ByteArray): ByteArray {
        val nowMs = System.currentTimeMillis()
        val secs = nowMs / 1_000L + AirPlayProtocol.NTP_EPOCH_OFFSET_S
        val frac = ((nowMs % 1_000L) / 1_000.0 * AirPlayProtocol.NTP_FRAC_SCALE).toLong()
        val out = ByteBuffer.allocate(AirPlayProtocol.NTP_PACKET_SIZE).order(ByteOrder.BIG_ENDIAN)
        out.put(0x80.toByte())
        out.put(0xD3.toByte())
        out.putShort(7)
        out.putInt(0)
        // Originate timestamp = client's transmit timestamp (bytes 24..31)
        out.put(request, 24, 8)
        // Receive timestamp & transmit timestamp
        out.putInt(secs.toInt())
        out.putInt(frac.toInt())
        out.putInt(secs.toInt())
        out.putInt(frac.toInt())
        return out.array()
    }

    override fun close() {
        closed.set(true)
        runCatching { socket.close() }
    }
}

@Suppress("TooManyFunctions", "LongParameterList")
public class AirPlayControl(
    private val host: String,
    private val label: String,
    private val port: Int = HapTransport.DEFAULT_PORT,
    private val features: String? = null,
    private val deviceId: String = "",
    private val modelName: String? = null,
    private val credentialsProvider: () -> HapCredentials? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
    private val pollMs: Long = POLL_MS,
    private val feedbackMs: Long = FEEDBACK_MS,
    private val polls: Boolean = true,
    private val random: SecureRandom = SecureRandom(),
) : CastControl {

    override val way: SendWay get() = SendWay.AIRPLAY

    override val format: CastFormat get() = CastFormat.HLS

    override val keepsAddressesPrivate: Boolean get() = true

    override var onEnded: (failed: Boolean) -> Unit = {}

    override var onLost: (reason: String) -> Unit = {}

    override var onPlaysNow: (playing: Boolean) -> Unit = {}

    override val model: String? get() = discoveredModel ?: modelName

    override val showsPictures: Boolean get() = AirPlayFeatures.takesVideo(activeFeatures) ?: true

    override val whyUnreachable: String? get() = unreachableReason

    override fun takes(file: FileKind): TakesFile = AirPlayFiles.takes(file)

    /** It is told one address and no more, so subtitles only come in the pieces. */
    override val readsSubtitlesBeside: Takes get() = Takes.NO

    private val sessionLock = Any()
    private val generation = AtomicInteger(0)
    private val msgId = AtomicInteger(0)
    private val v2State = AirPlayV2State()

    @Volatile private var discoveredFeatures: String? = null

    @Volatile private var discoveredDeviceId: String? = null

    @Volatile private var discoveredModel: String? = null

    @Volatile private var unreachableReason: String? = null

    @Volatile override var whyFailed: WhyItFailed? = null
        private set

    @Volatile private var latest: CastReading? = null

    @Volatile private var loaded = false

    @Volatile private var sawV1Playing = false

    @Volatile private var transport: HapTransport? = null

    @Volatile private var eventChannel: HapEventChannel? = null

    @Volatile private var timingServer: NtpTimingServer? = null

    @Volatile private var rtspUri: String? = null

    @Volatile private var rtspHeaders: Map<String, String> = emptyMap()

    @Volatile private var streamId: Int? = null

    @Volatile private var activeRoute: String = "unknown"

    @Volatile private var v1Headers: Map<String, String> = emptyMap()

    private val activeFeatures: String? get() = features ?: discoveredFeatures

    private val activeDeviceId: String get() = deviceId.ifEmpty { discoveredDeviceId.orEmpty() }

    override suspend fun reachable(): Boolean {
        return try {
            HapTransport(host, port, random = random).use { probe ->
                probe.connect()
                val resp = probe.exchange(
                    method = "GET",
                    uri = "/info",
                    protocol = "HTTP/1.1",
                    headers = mapOf("User-Agent" to AirPlayProtocol.RTSP_USER_AGENT),
                )
                if (resp.statusCode in HTTP_OK && resp.body.isNotEmpty()) {
                    parseInfoPayload(resp.body)
                }
            }
            unreachableReason = null
            activeRoute = AirPlayFeatures.routeName(activeFeatures)
            val support = AirPlayFeatures.videoSupport(activeFeatures)
            Diag.log(
                TAG,
                "dewidebug airplay reachable label=\"$label\" host=$host:$port route=$activeRoute " +
                    "features=$activeFeatures video_v1=${support?.first} video_v2=${support?.second} " +
                    "model=${model ?: "unknown"}",
            )
            true
        } catch (e: IOException) {
            Diag.warn(TAG, "dewidebug airplay $label ($host:$port) unreachable: ${e.message}")
            false
        }
    }

    private fun parseInfoPayload(body: ByteArray) {
        val map = runCatching { Bplist.decodeAny(body) as? Map<*, *> }.getOrNull() ?: return
        (map["model"] as? String)?.takeIf { it.isNotBlank() }?.let { discoveredModel = it }
        ((map["deviceID"] ?: map["macAddress"]) as? String)?.takeIf { it.isNotBlank() }
            ?.let { discoveredDeviceId = it }
        AirPlayProtocol.featuresFromInfo(map["features"])?.let { discoveredFeatures = it }
    }

    override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) {
        val gen = generation.incrementAndGet()
        teardownCurrent(sendStop = true)
        latest = null
        whyFailed = null
        sawV1Playing = false
        activeRoute = AirPlayFeatures.routeName(activeFeatures)
        Diag.log(
            TAG,
            "dewidebug airplay $label load route=$activeRoute from=${startAtMs}ms title=\"$title\"",
        )
        try {
            loaded = true
            if (activeRoute == ROUTE_V2) {
                loadV2(gen, url, startAtMs)
            } else {
                loadV1(gen, url, startAtMs)
            }
            if (polls) startLoops(gen)
        } catch (e: IOException) {
            failLoad(e)
        } catch (e: IllegalStateException) {
            failLoad(e)
        } catch (e: IllegalArgumentException) {
            failLoad(e)
        }
    }

    private fun failLoad(e: Exception) {
        Diag.warn(TAG, "dewidebug airplay $label load failed (${e.javaClass.simpleName}): ${e.message}", e)
        teardownCurrent(sendStop = false)
        loaded = false
        whyFailed = (e as? IOException)?.let { notReached(host, it) }
        onEnded(true)
    }

    private fun loadV2(gen: Int, url: String, startAtMs: Long) {
        val conn = HapTransport(host, port, random = random)
        conn.connect()
        val creds = credentialsProvider()
        val shared = creds?.let { conn.pairVerify(it) }
        val ntp = NtpTimingServer().also { it.start() }
        val sessionId = (random.nextInt() and Int.MAX_VALUE).coerceAtLeast(1)
        val uri = "rtsp://${conn.localAddress}/$sessionId"
        val dacp = "%016X".format(random.nextLong())
        val activeRemote = (random.nextInt() and Int.MAX_VALUE).toString()
        val headers = linkedMapOf(
            "User-Agent" to AirPlayProtocol.RTSP_USER_AGENT,
            "DACP-ID" to dacp,
            "Active-Remote" to activeRemote,
            "Client-Instance" to dacp,
            "Content-Type" to AirPlayProtocol.BINARY_PLIST_MIME,
        )

        synchronized(sessionLock) {
            transport = conn
            timingServer = ntp
            rtspUri = uri
            rtspHeaders = headers
        }

        val sessionUuid = UUID.randomUUID().toString().uppercase(Locale.US)
        val baseSetup = conn.exchange(
            method = "SETUP",
            uri = uri,
            headers = headers,
            body = Bplist.encode(AirPlayProtocol.setupBaseBody(sessionUuid, ntp.port)),
        )
        checkStatus(baseSetup, "SETUP base")
        val baseReply = Bplist.decode(baseSetup.body) as? Map<*, *>
        val eventPort = (baseReply?.get("eventPort") as? Number)?.toInt()

        if (eventPort != null && shared != null) {
            val ev = HapEventChannel(host, eventPort, shared) { cmd -> handleV2Command(gen, cmd) }
            ev.start()
            synchronized(sessionLock) { eventChannel = ev }
        }

        checkStatus(conn.exchange("RECORD", uri, headers = headers), "RECORD")
        checkStatus(conn.exchange("POST", "/feedback", headers = headers), "POST /feedback")

        val rcsBody = mapOf(
            "streams" to listOf(
                mapOf(
                    "type" to AirPlayProtocol.REMOTE_CONTROL_STREAM_TYPE,
                    "controlType" to AirPlayProtocol.VIDEO_CONTROL_TYPE,
                    "channelID" to "$activeDeviceId-RCS-2",
                    "clientUUID" to UUID.randomUUID().toString().uppercase(Locale.US),
                    "clientTypeUUID" to AirPlayProtocol.VIDEO_CLIENT_TYPE_UUID,
                ),
            ),
        )
        val rcsResp = conn.exchange("SETUP", uri, headers = headers, body = Bplist.encode(rcsBody))
        checkStatus(rcsResp, "SETUP stream 130")
        val rcsReply = Bplist.decode(rcsResp.body) as? Map<*, *>
        val streams = rcsReply?.get("streams") as? List<*>
        val firstStream = streams?.firstOrNull() as? Map<*, *>
        val sid = (firstStream?.get("streamID") as? Number)?.toInt()
            ?: throw IOException("SETUP type 130 response missing streamID")
        streamId = sid
        Diag.log(TAG, "dewidebug airplay $label v2 remote control stream ready streamID=$sid")

        val itemUuid = UUID.randomUUID().toString().uppercase(Locale.US)
        synchronized(v2State) { v2State.reset(itemUuid) }
        sendV2Command(
            mapOf("type" to "insertPlayQueueItem", "item" to AirPlayProtocol.queueItem(url, startAtMs, itemUuid))
        )
        sendV2Command(mapOf("type" to "setProperty", "property" to "actionAtItemEnd", "value" to 1))
        sendV2Command(mapOf("type" to "setRate", "rate" to 1.0))
    }

    private fun loadV1(gen: Int, url: String, startAtMs: Long) {
        val conn = HapTransport(host, port, random = random)
        conn.connect()
        credentialsProvider()?.let { conn.pairVerify(it) }
        synchronized(sessionLock) { transport = conn }
        val started = v1SessionHeaders()
        v1Headers = started
        val playBody = Bplist.encode(
            mapOf(
                "Content-Location" to url,
                "Start-Position" to (startAtMs / AirPlayProtocol.MS_PER_SECOND),
                "Start-Position-Seconds" to (startAtMs / AirPlayProtocol.MS_PER_SECOND),
                "uuid" to UUID.randomUUID().toString().uppercase(Locale.US),
            ),
        )
        val resp = conn.exchange(
            method = "POST",
            uri = "/play",
            protocol = "HTTP/1.1",
            headers = started + ("Content-Type" to AirPlayProtocol.BINARY_PLIST_MIME),
            body = playBody,
        )
        checkStatus(resp, "POST /play (gen=$gen)")
    }

    private fun v1SessionHeaders() = mapOf(
        "User-Agent" to AirPlayProtocol.RTSP_USER_AGENT,
        "X-Apple-Session-ID" to UUID.randomUUID().toString(),
    )

    private fun sendV2Command(command: Map<String, Any>) {
        val conn = transport ?: throw IOException("AirPlay transport not open")
        val sid = streamId ?: throw IOException("AirPlay v2 stream not set up")
        val headers = LinkedHashMap(rtspHeaders)
        headers["X-Apple-StreamID"] = sid.toString()
        val resp = conn.exchange(
            method = "POST",
            uri = "/command",
            headers = headers,
            body = AirPlayProtocol.wrapCommand(command),
        )
        checkStatus(resp, "POST /command ${command["type"]}")
    }

    private fun handleV2Command(gen: Int, command: Map<String, Any>) {
        if (gen != generation.get() || !loaded) return
        val outcome: AirPlayV2State.Outcome
        val reading: CastReading
        synchronized(v2State) {
            outcome = v2State.apply(command)
            reading = v2State.reading(clock())
        }
        when (outcome) {
            AirPlayV2State.Outcome.INFO -> heard(reading)
            AirPlayV2State.Outcome.ENDED -> {
                if (generation.compareAndSet(gen, gen + 1)) {
                    loaded = false
                    Diag.log(TAG, "dewidebug airplay $label v2 playback ended cleanly")
                    onEnded(false)
                }
            }
            AirPlayV2State.Outcome.FAILED -> {
                if (generation.compareAndSet(gen, gen + 1)) {
                    loaded = false
                    Diag.warn(TAG, "dewidebug airplay $label v2 playback failed: ${command["params"]}")
                    onEnded(true)
                }
            }
            AirPlayV2State.Outcome.NONE -> Unit
        }
    }

    private fun heard(reading: CastReading) {
        val before = latest?.playsNow
        latest = reading
        reading.playsNow?.takeIf { it != before }?.let(onPlaysNow)
    }

    public fun pollOnce() {
        val gen = generation.get()
        if (!loaded) return
        val askedAt = clock()
        try {
            if (activeRoute == ROUTE_V2) {
                sendV2Command(
                    mapOf(
                        "type" to "playbackInfo",
                        "kind" to "request",
                        "messageID" to msgId.incrementAndGet(),
                    ),
                )
            } else {
                pollV1(gen)
            }
        } catch (e: IOException) {
            val over = v1WasAtItsEnd(askedAt)
            Diag.warn(
                TAG,
                "dewidebug airplay $label poll failed: ${e.message}; last heard ${latest?.positionMs}ms of " +
                    "${latest?.durationMs}ms, so ${if (over) "the item is over" else "the TV is lost"}",
            )
            if (generation.compareAndSet(gen, gen + 1)) {
                loaded = false
                if (over) onEnded(false) else onLost("$label stopped answering")
            }
        }
    }

    private fun v1WasAtItsEnd(atMs: Long): Boolean {
        val last = latest?.takeIf { it.playing && activeRoute != ROUTE_V2 } ?: return false
        val durationMs = last.durationMs ?: return false
        return last.positionAt(atMs) >= durationMs - HANGS_UP_WITHIN_MS
    }

    private fun pollV1(gen: Int) {
        val conn = transport ?: return
        val resp = conn.exchange(
            method = "GET",
            uri = "/playback-info",
            protocol = "HTTP/1.1",
            headers = v1Headers,
        )
        if (resp.statusCode !in HTTP_OK || resp.body.isEmpty()) return
        val info = runCatching { Bplist.decodeAny(resp.body) as? Map<*, *> }.getOrNull() ?: return
        val reading = v1Reading(info)
        if (reading != null) {
            if (reading.playing && reading.durationMs != null) sawV1Playing = true
            heard(reading)
        } else if (sawV1Playing && (info["readyToPlay"] == false || info.isEmpty())) {
            if (generation.compareAndSet(gen, gen + 1)) {
                loaded = false
                Diag.log(TAG, "dewidebug airplay $label v1 playback ended cleanly")
                onEnded(false)
            }
        }
    }

    private fun v1Reading(info: Map<*, *>): CastReading? {
        val durationSec = (info["duration"] as? Number)?.toDouble()?.takeIf { it > 0.0 }
        val positionSec = (info["position"] as? Number)?.toDouble() ?: 0.0
        val rate = (info["rate"] as? Number)?.toDouble() ?: 0.0
        val playsWithoutALength = rate > 0.0 && positionSec > 0.0
        if (durationSec == null && !playsWithoutALength) return null
        return CastReading(
            positionMs = (positionSec * AirPlayProtocol.MS_PER_SECOND).toLong(),
            durationMs = durationSec?.let { (it * AirPlayProtocol.MS_PER_SECOND).toLong() },
            playing = rate > 0.0,
            atMs = clock(),
            paused = rate <= 0.0 && info["readyToPlay"] != false && info["playbackBufferEmpty"] != true,
        )
    }

    private fun startLoops(gen: Int) {
        thread(name = "airplay-poll-$label", isDaemon = true) {
            while (loaded && generation.get() == gen) {
                Thread.sleep(pollMs)
                if (!loaded || generation.get() != gen) break
                pollOnce()
            }
        }
        if (activeRoute == ROUTE_V2) {
            thread(name = "airplay-feedback-$label", isDaemon = true) {
                while (loaded && generation.get() == gen) {
                    Thread.sleep(feedbackMs)
                    if (!loaded || generation.get() != gen) break
                    runCatching {
                        transport?.exchange("POST", "/feedback", headers = rtspHeaders)
                    }.onFailure { e ->
                        Diag.log(TAG, "dewidebug airplay $label feedback heartbeat error: ${e.message}")
                    }
                }
            }
        }
    }

    override fun pause(paused: Boolean) {
        if (!loaded) return
        val targetRate = if (paused) 0.0 else 1.0
        try {
            if (activeRoute == ROUTE_V2) {
                sendV2Command(mapOf("type" to "setRate", "rate" to targetRate))
                synchronized(v2State) {
                    v2State.rate = targetRate
                    latest = v2State.reading(clock())
                }
            } else {
                transport?.exchange(
                    method = "POST",
                    uri = "/rate?value=$targetRate",
                    protocol = "HTTP/1.1",
                    headers = v1Headers,
                )
                latest = latest?.let {
                    CastReading(it.positionMs, it.durationMs, !paused, clock(), paused, it.isOwnGuess)
                }
            }
            Diag.log(TAG, "dewidebug airplay $label pause=$paused sent (route=$activeRoute)")
        } catch (e: IOException) {
            Diag.warn(TAG, "dewidebug airplay $label pause=$paused failed: ${e.message}")
        }
    }

    override fun seek(positionMs: Long) {
        if (!loaded) return
        val clamped = positionMs.coerceAtLeast(0L)
        try {
            if (activeRoute == ROUTE_V2) {
                val uuid = synchronized(v2State) { v2State.itemUuid }
                if (uuid == null) {
                    Diag.log(TAG, "dewidebug airplay $label v2 seek ${clamped}ms skipped: no item uuid yet")
                    return
                }
                sendV2Command(
                    mapOf(
                        "type" to "seek",
                        "kind" to "request",
                        "messageID" to msgId.incrementAndGet(),
                        "item" to mapOf("uuid" to uuid),
                        "time" to AirPlayProtocol.cmTimeMs(clamped),
                    ),
                )
                synchronized(v2State) {
                    v2State.askedFor(clamped)
                    latest = v2State.reading(clock())
                }
            } else {
                val seconds = clamped / AirPlayProtocol.MS_PER_SECOND
                transport?.exchange(
                    method = "POST",
                    uri = "/scrub?position=$seconds",
                    protocol = "HTTP/1.1",
                    headers = v1Headers,
                )
                latest = latest?.movedTo(clamped, clock())
            }
            Diag.log(TAG, "dewidebug airplay $label seek=${clamped}ms sent (route=$activeRoute)")
        } catch (e: IOException) {
            Diag.warn(TAG, "dewidebug airplay $label seek=${clamped}ms failed: ${e.message}")
        }
    }

    override fun volume(percent: Int) {
        Diag.log(TAG, "dewidebug airplay $label volume $percent% refused: ${volumeRefusal()}")
    }

    override fun volumeRefusal(): String =
        "AirPlay URL playback has no volume of its own; the TV's volume is controlled on the TV"

    override fun volumePercent(): Int? = null

    override fun stop() {
        generation.incrementAndGet()
        loaded = false
        teardownCurrent(sendStop = true)
        latest = null
    }

    override fun release() {
        stop()
        Diag.log(TAG, "dewidebug airplay $label released")
    }

    override fun reading(): CastReading? = latest

    private fun teardownCurrent(sendStop: Boolean) {
        val conn: HapTransport?
        val ev: HapEventChannel?
        val ntp: NtpTimingServer?
        val uri: String?
        val headers: Map<String, String>
        val route: String
        synchronized(sessionLock) {
            conn = transport
            ev = eventChannel
            ntp = timingServer
            uri = rtspUri
            headers = rtspHeaders
            route = activeRoute
            transport = null
            eventChannel = null
            timingServer = null
            rtspUri = null
            streamId = null
        }
        if (sendStop && conn != null && conn.isOpen) {
            runCatching {
                if (route == ROUTE_V2 && uri != null) {
                    conn.exchange("TEARDOWN", uri, headers = headers)
                } else if (route != ROUTE_V2) {
                    conn.exchange(
                        method = "POST",
                        uri = "/stop",
                        protocol = "HTTP/1.1",
                        headers = v1Headers,
                    )
                }
            }
        }
        runCatching { ev?.close() }
        runCatching { ntp?.close() }
        runCatching { conn?.close() }
    }

    private fun checkStatus(resp: RtspResponse, step: String) {
        if (resp.statusCode == HTTP_AUTH_REQUIRED || resp.statusCode == HTTP_FORBIDDEN) {
            unreachableReason = "AirPlay needs pairing first"
            throw IOException("$step refused (HTTP ${resp.statusCode}): AirPlay pairing required")
        }
        if (resp.statusCode !in HTTP_OK) {
            throw IOException("$step failed with status ${resp.statusCode} ${resp.reason}")
        }
    }

    private companion object {
        const val TAG = "cast-target"
        const val ROUTE_V2 = "video-v2"
        const val POLL_MS = 1_000L
        const val FEEDBACK_MS = 2_000L
        const val HANGS_UP_WITHIN_MS = 2_000L
        const val HTTP_FORBIDDEN = 403
        const val HTTP_AUTH_REQUIRED = 470
        val HTTP_OK = 200..299
    }
}
