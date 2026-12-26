package com.dewijones92.totum.playback.cast.airplay

import com.dewijones92.totum.playback.cast.discovery.AirPlayFeatures
import java.io.IOException
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

@Suppress("MagicNumber", "TooManyFunctions")
internal class FakeAirPlayServer(
    val pin: String = "4829",
    val v2Only: Boolean = true,
    val features: String = if (v2Only) "0x7F8AD0,0x38BCF46" else "0x1F",
    val model: String = if (v2Only) "OLED65C24LA" else "AppleTV3,2",
    val deviceId: String = "AA:BB:CC:DD:EE:FF",
) : AutoCloseable {

    private val random = SecureRandom()
    val serverAuthPriv: ByteArray = ByteArray(32).also(random::nextBytes)
    val serverAuthPub: ByteArray = AirPlayCrypto.ed25519PublicKey(serverAuthPriv)
    val serverId: ByteArray = deviceId.toByteArray(Charsets.US_ASCII)

    private val mainSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val eventServerSocket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    private val closed = AtomicBoolean(false)
    private val eventCSeq = AtomicInteger(0)
    private val clients = CopyOnWriteArrayList<Socket>()
    private val events = Executors.newSingleThreadExecutor { work ->
        Thread(work, "fake-airplay-tells").apply { isDaemon = true }
    }

    val port: Int get() = mainSocket.localPort
    val eventPort: Int get() = eventServerSocket.localPort

    val requests = CopyOnWriteArrayList<String>()
    val v2Commands = CopyOnWriteArrayList<Map<String, Any>>()
    val v1Calls = CopyOnWriteArrayList<String>()
    val v1Sessions = CopyOnWriteArrayList<String>()
    val v1Items = CopyOnWriteArrayList<String>()
    val pairedClients = mutableMapOf<String, ByteArray>()

    @Volatile var itemUuid: String? = null

    @Volatile var positionMs: Long = 4_083L

    @Volatile var durationMs: Long = 600_000L

    @Volatile var rate: Double = 0.0

    @Volatile var playbackState: String = "loading"

    @Volatile var v1Ended: Boolean = false

    @Volatile var hangsUpWhenAsked: Boolean = false

    @Volatile var refusesItems = false

    @Volatile var away = false
        set(value) {
            field = value
            if (value) clients.forEach { runCatching { it.close() } }
        }

    @Volatile var lastEventChannel: HapCipherChannel? = null

    @Volatile var eventChannelConnected = CountDownLatch(1)

    @Volatile var lastSharedSecret: ByteArray? = null

    init {
        thread(name = "fake-airplay-main-$port", isDaemon = true) { acceptMain() }
        thread(name = "fake-airplay-events-$eventPort", isDaemon = true) { acceptEvents() }
    }

    private fun acceptMain() {
        while (!closed.get()) {
            val client = try {
                mainSocket.accept()
            } catch (_: IOException) {
                break
            }
            clients += client
            if (away) client.close()
            thread(name = "fake-airplay-conn-${client.port}", isDaemon = true) { handleClient(client) }
        }
    }

    private fun acceptEvents() {
        while (!closed.get()) {
            val client = try {
                eventServerSocket.accept()
            } catch (_: IOException) {
                break
            }
            val shared = lastSharedSecret
            if (shared != null) attachEventChannel(client, shared)
        }
    }

    private fun attachEventChannel(client: Socket, shared: ByteArray) {
        val salt = "Events-Salt".toByteArray(Charsets.US_ASCII)
        val serverOutKey = AirPlayCrypto.hkdfSha512(
            shared,
            salt,
            "Events-Write-Encryption-Key".toByteArray(Charsets.US_ASCII),
            32,
        )
        val serverInKey = AirPlayCrypto.hkdfSha512(
            shared,
            salt,
            "Events-Read-Encryption-Key".toByteArray(Charsets.US_ASCII),
            32,
        )
        lastEventChannel = HapCipherChannel(
            client.getInputStream(),
            client.getOutputStream(),
            serverOutKey,
            serverInKey,
        )
        eventChannelConnected.countDown()
    }

    fun pushEvent(event: Map<String, Any>) {
        eventChannelConnected.await(2, TimeUnit.SECONDS)
        val ch = checkNotNull(lastEventChannel) { "event channel not connected" }
        synchronized(ch) {
            val body = AirPlayProtocol.wrapCommand(event)
            val wire = WireCodec.serializeRequest(
                method = "POST",
                uri = "/command",
                protocol = "RTSP/1.0",
                headers = mapOf(
                    "CSeq" to eventCSeq.incrementAndGet().toString(),
                    "Content-Type" to AirPlayProtocol.BINARY_PLIST_MIME,
                ),
                body = body,
            )
            ch.writeAll(wire)
            val reply = WireCodec.readResponse(ch::readByte, ch::readExact)
            check(reply.statusCode == 200) { "client failed to ACK event: ${reply.statusCode}" }
        }
    }

    private class SrpState(
        val salt: ByteArray,
        val serverPriv: BigInteger,
        val verifier: BigInteger,
        val serverPub: BigInteger,
        var sessionKey: ByteArray = ByteArray(0),
    )

    private class VerifyState(
        val serverEphPub: ByteArray,
        val clientEphPub: ByteArray,
        val shared: ByteArray,
        val sessionKey: ByteArray,
    )

    private class ConnState {
        var cipher: HapCipherChannel? = null
        var srp: SrpState? = null
        var verify: VerifyState? = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            val rawIn = s.getInputStream()
            val rawOut = s.getOutputStream()
            val state = ConnState()

            while (!closed.get()) {
                val req = nextToAnswer(state.cipher, rawIn) ?: break
                val respHeaders = linkedMapOf<String, String>()
                req.headers["cseq"]?.let { respHeaders["CSeq"] = it }
                val (reply, enableKeys) = dispatchRequest(req, state)
                respHeaders["Content-Type"] = reply.third
                val reason = if (reply.first == 200) "OK" else "ERR"
                val wire = WireCodec.serializeResponse(req.protocol, reply.first, reason, respHeaders, reply.second)
                writeReply(state.cipher, rawOut, wire)
                if (enableKeys != null) {
                    state.cipher = HapCipherChannel(rawIn, rawOut, enableKeys.first, enableKeys.second)
                }
            }
        }
    }

    private fun nextToAnswer(cipher: HapCipherChannel?, rawIn: java.io.InputStream): RtspRequest? {
        val req = readNextRequest(cipher, rawIn) ?: return null
        requests += "${req.method} ${req.uri}"
        return req.takeUnless { hangsUpWhenAsked && it.uri == "/playback-info" }
    }

    private fun readNextRequest(cipher: HapCipherChannel?, rawIn: java.io.InputStream): RtspRequest? = try {
        if (cipher != null) {
            WireCodec.readRequest(cipher::readByte, cipher::readExact)
        } else {
            WireCodec.readRequest(rawIn::read) { n -> readRawExact(rawIn, n) }
        }
    } catch (_: IOException) {
        null
    }

    private fun writeReply(cipher: HapCipherChannel?, rawOut: java.io.OutputStream, wire: ByteArray) {
        if (cipher != null) {
            cipher.writeAll(wire)
        } else {
            rawOut.write(wire)
            rawOut.flush()
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun dispatchRequest(
        req: RtspRequest,
        state: ConnState,
    ): Pair<Triple<Int, ByteArray, String>, Pair<ByteArray, ByteArray>?> {
        if (req.method == "POST" && req.uri == "/pair-verify") {
            val (newVerify, answer, keys) = handlePairVerify(req.body, state.verify)
            state.verify = newVerify
            return answer to keys
        }
        val answer = when {
            req.method == "GET" && req.uri == "/info" -> handleInfo()
            req.method == "POST" && req.uri == "/pair-pin-start" -> Triple(200, ByteArray(0), "text/plain")
            req.method == "POST" && req.uri == "/pair-setup" -> {
                val (newSrp, ans) = handlePairSetup(req.body, state.srp)
                state.srp = newSrp
                ans
            }
            req.method == "SETUP" -> handleSetup(req.body)
            req.method == "RECORD" -> Triple(200, ByteArray(0), "text/plain")
            req.method == "TEARDOWN" -> Triple(200, ByteArray(0), "text/plain").also { rate = 0.0 }
            req.method == "POST" && req.uri == "/feedback" -> Triple(200, ByteArray(0), "text/plain")
            req.method == "POST" && req.uri == "/command" -> handleV2Command(req.body)
            !v2Only -> dispatchV1(req)
            req.method == "PUT" -> Triple(501, ByteArray(0), "text/plain")
            else -> Triple(404, ByteArray(0), "text/plain")
        }
        return answer to null
    }

    private fun handleInfo(): Triple<Int, ByteArray, String> {
        val info = Bplist.encode(
            mapOf(
                "model" to model,
                "deviceID" to deviceId,
                "features" to (AirPlayFeatures.featureBits(features) ?: 0L),
            ),
        )
        return Triple(200, info, AirPlayProtocol.BINARY_PLIST_MIME)
    }

    private fun dispatchV1(req: RtspRequest): Triple<Int, ByteArray, String> {
        req.headers["x-apple-session-id"]?.let(v1Sessions::add)
        return answerV1(req)
    }

    private fun answerV1(req: RtspRequest): Triple<Int, ByteArray, String> = when {
        req.method == "POST" && req.uri == "/play" -> handleV1Play(req)
        req.method == "GET" && req.uri == "/playback-info" -> handleV1Info()
        req.method == "POST" && req.uri.startsWith("/rate") -> {
            v1Calls += req.uri
            rate = req.uri.substringAfter("value=").toDoubleOrNull() ?: 0.0
            Triple(200, ByteArray(0), "text/plain")
        }
        req.method == "POST" && req.uri.startsWith("/scrub") -> {
            v1Calls += req.uri
            val sec = req.uri.substringAfter("position=").toDoubleOrNull() ?: 0.0
            positionMs = (sec * 1_000.0).toLong()
            Triple(200, ByteArray(0), "text/plain")
        }
        req.method == "POST" && req.uri == "/stop" -> {
            v1Calls += "/stop"
            rate = 0.0
            Triple(200, ByteArray(0), "text/plain")
        }
        else -> Triple(404, ByteArray(0), "text/plain")
    }

    private fun handlePairSetup(body: ByteArray, current: SrpState?): Pair<SrpState?, Triple<Int, ByteArray, String>> {
        val tlv = Tlv8.decode(body)
        return when (tlv[Tlv8.TAG_STATE]?.firstOrNull()?.toInt() ?: 0) {
            1 -> handlePairSetupM1()
            3 -> handlePairSetupM3(tlv, checkNotNull(current))
            5 -> handlePairSetupM5(tlv, checkNotNull(current))
            else -> current to Triple(400, ByteArray(0), "text/plain")
        }
    }

    private fun handlePairSetupM1(): Pair<SrpState, Triple<Int, ByteArray, String>> {
        val salt = ByteArray(16).also(random::nextBytes)
        val serverPriv = BigInteger(1, ByteArray(32).also(random::nextBytes)).mod(SrpClient.N)
        val inner = AirPlayCrypto.sha512("Pair-Setup:$pin".toByteArray(Charsets.UTF_8))
        val x = BigInteger(1, AirPlayCrypto.sha512(salt, inner))
        val v = SrpClient.G.modPow(x, SrpClient.N)
        val b = SrpClient.K_MULTIPLIER.multiply(v)
            .add(SrpClient.G.modPow(serverPriv, SrpClient.N)).mod(SrpClient.N)
        val next = SrpState(salt, serverPriv, v, b)
        val reply = Tlv8.encode(
            listOf(
                Tlv8.TAG_STATE to byteArrayOf(0x02),
                Tlv8.TAG_SALT to salt,
                Tlv8.TAG_PUBLIC_KEY to SrpClient.toMinimalUnsigned(b),
            ),
        )
        return next to Triple(200, reply, "application/octet-stream")
    }

    private fun handlePairSetupM3(
        tlv: Map<Int, ByteArray>,
        st: SrpState,
    ): Pair<SrpState, Triple<Int, ByteArray, String>> {
        val aBytes = tlv[Tlv8.TAG_PUBLIC_KEY]!!
        val clientM1 = tlv[Tlv8.TAG_PROOF]!!
        val aInt = BigInteger(1, aBytes)
        val u = BigInteger(1, AirPlayCrypto.sha512(SrpClient.padToN(aInt), SrpClient.padToN(st.serverPub)))
        val s = aInt.multiply(st.verifier.modPow(u, SrpClient.N)).mod(SrpClient.N).modPow(st.serverPriv, SrpClient.N)
        val k = AirPlayCrypto.sha512(SrpClient.toMinimalUnsigned(s))
        val hN = AirPlayCrypto.sha512(SrpClient.N_BYTES)
        val hG = AirPlayCrypto.sha512(SrpClient.toMinimalUnsigned(SrpClient.G))
        val hXor = ByteArray(hN.size) { i -> (hN[i].toInt() xor hG[i].toInt()).toByte() }
        val hI = AirPlayCrypto.sha512("Pair-Setup".toByteArray(Charsets.UTF_8))
        val expectedM1 = AirPlayCrypto.sha512(hXor, hI, st.salt, aBytes, SrpClient.toMinimalUnsigned(st.serverPub), k)
        if (!MessageDigest.isEqual(clientM1, expectedM1)) {
            val err = Tlv8.encode(listOf(Tlv8.TAG_STATE to byteArrayOf(0x04), Tlv8.TAG_ERROR to byteArrayOf(0x02)))
            return st to Triple(200, err, "application/octet-stream")
        }
        st.sessionKey = k
        val m2 = AirPlayCrypto.sha512(aBytes, expectedM1, k)
        val reply = Tlv8.encode(listOf(Tlv8.TAG_STATE to byteArrayOf(0x04), Tlv8.TAG_PROOF to m2))
        return st to Triple(200, reply, "application/octet-stream")
    }

    private fun handlePairSetupM5(
        tlv: Map<Int, ByteArray>,
        st: SrpState,
    ): Pair<SrpState, Triple<Int, ByteArray, String>> {
        val encKey = AirPlayCrypto.hkdfSha512(
            st.sessionKey,
            "Pair-Setup-Encrypt-Salt".toByteArray(Charsets.US_ASCII),
            "Pair-Setup-Encrypt-Info".toByteArray(Charsets.US_ASCII),
            32,
        )
        val plain5 = AirPlayCrypto.chacha20Poly1305Decrypt(
            encKey,
            "PS-Msg05".toByteArray(Charsets.US_ASCII),
            tlv[Tlv8.TAG_ENCRYPTED_DATA]!!,
        )
        val sub5 = Tlv8.decode(plain5)
        val clientId = sub5[Tlv8.TAG_IDENTIFIER]!!
        val clientPub = sub5[Tlv8.TAG_PUBLIC_KEY]!!
        val clientSig = sub5[Tlv8.TAG_SIGNATURE]!!
        val iosDeviceX = AirPlayCrypto.hkdfSha512(
            st.sessionKey,
            "Pair-Setup-Controller-Sign-Salt".toByteArray(Charsets.US_ASCII),
            "Pair-Setup-Controller-Sign-Info".toByteArray(Charsets.US_ASCII),
            32,
        )
        check(AirPlayCrypto.ed25519Verify(clientPub, iosDeviceX + clientId + clientPub, clientSig))
        pairedClients[String(clientId, Charsets.US_ASCII)] = clientPub

        val accessoryX = AirPlayCrypto.hkdfSha512(
            st.sessionKey,
            "Pair-Setup-Accessory-Sign-Salt".toByteArray(Charsets.US_ASCII),
            "Pair-Setup-Accessory-Sign-Info".toByteArray(Charsets.US_ASCII),
            32,
        )
        val serverSig = AirPlayCrypto.ed25519Sign(serverAuthPriv, accessoryX + serverId + serverAuthPub)
        val sub6 = Tlv8.encode(
            listOf(
                Tlv8.TAG_IDENTIFIER to serverId,
                Tlv8.TAG_PUBLIC_KEY to serverAuthPub,
                Tlv8.TAG_SIGNATURE to serverSig,
            ),
        )
        val enc6 = AirPlayCrypto.chacha20Poly1305Encrypt(encKey, "PS-Msg06".toByteArray(Charsets.US_ASCII), sub6)
        val reply = Tlv8.encode(listOf(Tlv8.TAG_STATE to byteArrayOf(0x06), Tlv8.TAG_ENCRYPTED_DATA to enc6))
        return st to Triple(200, reply, "application/octet-stream")
    }

    private fun handlePairVerify(
        body: ByteArray,
        current: VerifyState?,
    ): Triple<VerifyState?, Triple<Int, ByteArray, String>, Pair<ByteArray, ByteArray>?> {
        val tlv = Tlv8.decode(body)
        val state = tlv[Tlv8.TAG_STATE]?.firstOrNull()?.toInt() ?: 0
        return when (state) {
            1 -> {
                val clientEphPub = tlv[Tlv8.TAG_PUBLIC_KEY]!!
                val serverEphPriv = ByteArray(32).also(random::nextBytes)
                val serverEphPub = AirPlayCrypto.x25519Base(serverEphPriv)
                val shared = AirPlayCrypto.x25519(serverEphPriv, clientEphPub)
                val sessionKey = AirPlayCrypto.hkdfSha512(
                    shared,
                    "Pair-Verify-Encrypt-Salt".toByteArray(Charsets.US_ASCII),
                    "Pair-Verify-Encrypt-Info".toByteArray(Charsets.US_ASCII),
                    32,
                )
                val sig = AirPlayCrypto.ed25519Sign(serverAuthPriv, serverEphPub + serverId + clientEphPub)
                val sub2 = Tlv8.encode(
                    listOf(Tlv8.TAG_IDENTIFIER to serverId, Tlv8.TAG_SIGNATURE to sig),
                )
                val enc2 = AirPlayCrypto.chacha20Poly1305Encrypt(
                    sessionKey,
                    "PV-Msg02".toByteArray(Charsets.US_ASCII),
                    sub2,
                )
                val reply = Tlv8.encode(
                    listOf(
                        Tlv8.TAG_STATE to byteArrayOf(0x02),
                        Tlv8.TAG_PUBLIC_KEY to serverEphPub,
                        Tlv8.TAG_ENCRYPTED_DATA to enc2,
                    ),
                )
                Triple(
                    VerifyState(serverEphPub, clientEphPub, shared, sessionKey),
                    Triple(200, reply, "application/octet-stream"),
                    null
                )
            }
            3 -> {
                val st = checkNotNull(current)
                val plain3 = AirPlayCrypto.chacha20Poly1305Decrypt(
                    st.sessionKey,
                    "PV-Msg03".toByteArray(Charsets.US_ASCII),
                    tlv[Tlv8.TAG_ENCRYPTED_DATA]!!,
                )
                val sub3 = Tlv8.decode(plain3)
                val clientId = sub3[Tlv8.TAG_IDENTIFIER]!!
                val clientSig = sub3[Tlv8.TAG_SIGNATURE]!!
                val clientPub = pairedClients[String(clientId, Charsets.US_ASCII)]
                val sigOk = clientPub != null && AirPlayCrypto.ed25519Verify(
                    clientPub,
                    st.clientEphPub + clientId + st.serverEphPub,
                    clientSig,
                )
                if (!sigOk) {
                    val err = Tlv8.encode(
                        listOf(Tlv8.TAG_STATE to byteArrayOf(0x04), Tlv8.TAG_ERROR to byteArrayOf(0x02)),
                    )
                    return Triple(st, Triple(200, err, "application/octet-stream"), null)
                }
                lastSharedSecret = st.shared
                val salt = "Control-Salt".toByteArray(Charsets.US_ASCII)
                // Server writes with Control-Read-Encryption-Key, reads with Control-Write-Encryption-Key
                val serverOutKey = AirPlayCrypto.hkdfSha512(
                    st.shared,
                    salt,
                    "Control-Read-Encryption-Key".toByteArray(Charsets.US_ASCII),
                    32,
                )
                val serverInKey = AirPlayCrypto.hkdfSha512(
                    st.shared,
                    salt,
                    "Control-Write-Encryption-Key".toByteArray(Charsets.US_ASCII),
                    32,
                )
                val reply = Tlv8.encode(listOf(Tlv8.TAG_STATE to byteArrayOf(0x04)))
                Triple(st, Triple(200, reply, "application/octet-stream"), serverOutKey to serverInKey)
            }
            else -> Triple(current, Triple(400, ByteArray(0), "text/plain"), null)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun handleSetup(body: ByteArray): Triple<Int, ByteArray, String> {
        val plist = Bplist.decode(body) as Map<String, Any>
        val streams = plist["streams"] as? List<Map<String, Any>>
        val reply = if (streams != null) {
            mapOf("streams" to listOf(mapOf("streamID" to STREAM_ID, "type" to (streams[0]["type"] ?: 130))))
        } else {
            eventChannelConnected = CountDownLatch(1)
            mapOf("eventPort" to eventPort, "timingPort" to 0)
        }
        return Triple(200, Bplist.encode(reply), AirPlayProtocol.BINARY_PLIST_MIME)
    }

    @Suppress("UNCHECKED_CAST")
    private fun handleV2Command(body: ByteArray): Triple<Int, ByteArray, String> {
        val inner = HapEventChannel.decodeVideoCommand(body) ?: return Triple(400, ByteArray(0), "text/plain")
        v2Commands += inner
        when (inner["type"]) {
            "insertPlayQueueItem" -> (inner["item"] as? Map<String, Any>)?.let(::itemCame)
            "setRate" -> {
                rate = (inner["rate"] as? Number)?.toDouble() ?: 0.0
                playbackState = if (rate > 0.0) "playing" else "paused"
                events.execute {
                    pushEvent(
                        mapOf(
                            "type" to "playbackState",
                            "name" to playbackState,
                            "params" to infoPayload(),
                        ),
                    )
                }
            }
            "playbackInfo" -> {
                val mid = inner["messageID"] ?: 0
                events.execute {
                    pushEvent(
                        mapOf(
                            "type" to "playbackInfo",
                            "kind" to "response",
                            "messageID" to mid,
                            "info" to infoPayload(),
                        ),
                    )
                }
            }
            "seek" -> {
                val item = inner["item"] as? Map<*, *>
                val time = inner["time"] as? Map<*, *>
                if (inner["kind"] == "request" && item?.get("uuid") == itemUuid && time != null) {
                    val value = (time["value"] as Number).toDouble()
                    val timescale = (time["timescale"] as Number).toDouble()
                    positionMs = (value * 1_000.0 / timescale).toLong()
                    val mid = inner["messageID"] ?: 0
                    events.execute {
                        pushEvent(
                            mapOf(
                                "type" to "seek",
                                "kind" to "response",
                                "messageID" to mid,
                                "position" to AirPlayProtocol.cmTimeMs(positionMs),
                            ),
                        )
                    }
                }
            }
        }
        return Triple(200, ByteArray(0), "text/plain")
    }

    private fun itemCame(item: Map<String, Any>) {
        val uuid = item["uuid"] as? String ?: return
        itemUuid = uuid
        positionMs = AirPlayProtocol.cmTimeSeconds(item["Start-Position"])?.let { (it * 1_000.0).toLong() } ?: 0L
        val told = if (refusesItems) {
            mapOf("type" to "notification", "name" to "itemFailedToPlayToEnd", "params" to "refused")
        } else {
            mapOf("type" to "notification", "name" to "currentItemChanged", "itemCurrent" to mapOf("uuid" to uuid))
        }
        events.execute { pushEvent(told) }
    }

    private fun infoPayload(): Map<String, Any> = linkedMapOf(
        "rate" to rate,
        "readyToPlay" to (playbackState != "loading"),
        "position" to AirPlayProtocol.cmTimeMs(positionMs),
        "duration" to AirPlayProtocol.cmTimeMs(durationMs),
        "playbackState" to playbackState,
        "item" to mapOf("uuid" to (itemUuid ?: "")),
    )

    @Suppress("UNCHECKED_CAST")
    private fun handleV1Play(req: RtspRequest): Triple<Int, ByteArray, String> {
        val plist = Bplist.decodeAny(req.body) as Map<String, Any>
        val uuid = plist["uuid"] as? String
        if (refusesItems) return Triple(500, ByteArray(0), "text/plain")
        if (req.headers["x-apple-session-id"] == null || uuid == null || plist["Start-Position-Seconds"] !is Double) {
            return Triple(400, ByteArray(0), "text/plain")
        }
        v1Items += uuid
        v1Calls += "play:${plist["Content-Location"]}@${plist["Start-Position"]}"
        positionMs = (((plist["Start-Position"] as? Number)?.toDouble() ?: 0.0) * 1_000.0).toLong()
        rate = 1.0
        v1Ended = false
        return Triple(200, ByteArray(0), "text/plain")
    }

    private fun handleV1Info(): Triple<Int, ByteArray, String> {
        val xml = if (v1Ended) {
            """<?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict>""" +
                """<key>readyToPlay</key><false/></dict></plist>"""
        } else {
            """<?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict>""" +
                """<key>duration</key><real>${durationMs / 1_000.0}</real>""" +
                """<key>position</key><real>${positionMs / 1_000.0}</real>""" +
                """<key>rate</key><real>$rate</real>""" +
                """<key>readyToPlay</key><true/></dict></plist>"""
        }
        return Triple(200, xml.toByteArray(Charsets.UTF_8), "text/x-apple-plist+xml")
    }

    override fun close() {
        closed.set(true)
        runCatching { mainSocket.close() }
        runCatching { eventServerSocket.close() }
        events.shutdownNow()
    }

    companion object {
        const val STREAM_ID = 6
    }
}
