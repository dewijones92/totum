package com.dewijones92.totum.playback.cast.airplay

import com.dewijones92.totum.common.Diag
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

public class RtspResponse(
    public val statusCode: Int,
    public val reason: String,
    public val headers: Map<String, String>,
    public val body: ByteArray,
)

public class RtspRequest(
    public val method: String,
    public val uri: String,
    public val protocol: String,
    public val headers: Map<String, String>,
    public val body: ByteArray,
)

internal class HapCipherChannel(
    private val rawIn: InputStream,
    private val rawOut: OutputStream,
    private val outputKey: ByteArray,
    private val inputKey: ByteArray,
) {
    private var outCounter = 0L
    private var inCounter = 0L
    private var readBuf = ByteArray(0)
    private var readPos = 0

    fun writeAll(plaintext: ByteArray) {
        var offset = 0
        while (offset < plaintext.size) {
            val len = (plaintext.size - offset).coerceAtMost(MAX_FRAME_BYTES)
            val chunk = plaintext.copyOfRange(offset, offset + len)
            val aad = byteArrayOf(
                (len and BYTE_MASK).toByte(),
                ((len ushr BITS_PER_BYTE) and BYTE_MASK).toByte(),
            )
            val nonce = AirPlayCrypto.counterNonce(outCounter++)
            val sealed = AirPlayCrypto.chacha20Poly1305Encrypt(outputKey, nonce, chunk, aad)
            rawOut.write(aad)
            rawOut.write(sealed)
            offset += len
        }
        rawOut.flush()
    }

    fun readByte(): Int {
        if (readPos >= readBuf.size) {
            if (!fill()) return -1
        }
        return readBuf[readPos++].toInt() and BYTE_MASK
    }

    fun readExact(count: Int): ByteArray {
        val out = ByteArray(count)
        var got = 0
        while (got < count) {
            if (readPos >= readBuf.size && !fill()) {
                throw EOFException("HAP stream closed after $got of $count bytes")
            }
            val take = (readBuf.size - readPos).coerceAtMost(count - got)
            System.arraycopy(readBuf, readPos, out, got, take)
            readPos += take
            got += take
        }
        return out
    }

    private fun fill(): Boolean {
        val aad = ByteArray(2)
        val first = rawIn.read()
        if (first < 0) return false
        aad[0] = first.toByte()
        val second = rawIn.read()
        if (second < 0) throw EOFException("truncated HAP frame length")
        aad[1] = second.toByte()
        val plainLen = (aad[0].toInt() and BYTE_MASK) or ((aad[1].toInt() and BYTE_MASK) shl BITS_PER_BYTE)
        val encrypted = readRawExact(rawIn, plainLen + TAG_BYTES)
        val nonce = AirPlayCrypto.counterNonce(inCounter++)
        readBuf = try {
            AirPlayCrypto.chacha20Poly1305Decrypt(inputKey, nonce, encrypted, aad)
        } catch (e: GeneralSecurityException) {
            throw IOException("HAP frame decryption failed at counter ${inCounter - 1}", e)
        }
        readPos = 0
        return true
    }

    private companion object {
        const val MAX_FRAME_BYTES = 1024
        const val TAG_BYTES = 16
        const val BYTE_MASK = 0xFF
        const val BITS_PER_BYTE = 8
    }
}

internal object WireCodec {

    private const val MAX_HEADER_BYTES = 64 * 1024
    private const val STATUS_LINE_PARTS = 3
    private const val CRLF_CRLF_LEN = 4

    fun serializeRequest(
        method: String,
        uri: String,
        protocol: String,
        headers: Map<String, String>,
        body: ByteArray,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val sb = StringBuilder()
        sb.append(method).append(' ').append(uri).append(' ').append(protocol).append("\r\n")
        var hasLength = false
        for ((k, v) in headers) {
            if (k.equals("Content-Length", ignoreCase = true)) hasLength = true
            sb.append(k).append(": ").append(v).append("\r\n")
        }
        if (!hasLength && body.isNotEmpty()) {
            sb.append("Content-Length: ").append(body.size).append("\r\n")
        }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (body.isNotEmpty()) out.write(body)
        return out.toByteArray()
    }

    fun serializeResponse(
        protocol: String,
        statusCode: Int,
        reason: String,
        headers: Map<String, String>,
        body: ByteArray,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val sb = StringBuilder()
        sb.append(protocol).append(' ').append(statusCode).append(' ').append(reason).append("\r\n")
        var hasLength = false
        for ((k, v) in headers) {
            if (k.equals("Content-Length", ignoreCase = true)) hasLength = true
            sb.append(k).append(": ").append(v).append("\r\n")
        }
        if (!hasLength) {
            sb.append("Content-Length: ").append(body.size).append("\r\n")
        }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (body.isNotEmpty()) out.write(body)
        return out.toByteArray()
    }

    fun readResponse(readByte: () -> Int, readExact: (Int) -> ByteArray): RtspResponse {
        val headerBlock = readHeaderBlock(readByte)
            ?: throw EOFException("connection closed before response status line")
        val lines = headerBlock.split("\r\n")
        val statusParts = lines.first().split(' ', limit = STATUS_LINE_PARTS)
        val code = statusParts.getOrNull(1)?.toIntOrNull()
            ?: throw IOException("malformed response status line: ${lines.first()}")
        val reason = statusParts.getOrNull(2).orEmpty()
        val headers = parseHeaders(lines)
        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        val body = if (contentLength > 0) readExact(contentLength) else ByteArray(0)
        return RtspResponse(code, reason, headers, body)
    }

    fun readRequest(readByte: () -> Int, readExact: (Int) -> ByteArray): RtspRequest? {
        val headerBlock = readHeaderBlock(readByte) ?: return null
        val lines = headerBlock.split("\r\n")
        val reqParts = lines.first().split(' ', limit = STATUS_LINE_PARTS)
        if (reqParts.size < STATUS_LINE_PARTS) throw IOException("malformed request line: ${lines.first()}")
        val headers = parseHeaders(lines)
        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        val body = if (contentLength > 0) readExact(contentLength) else ByteArray(0)
        return RtspRequest(reqParts[0], reqParts[1], reqParts[2], headers, body)
    }

    private fun parseHeaders(lines: List<String>): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        return headers
    }

    private fun readHeaderBlock(readByte: () -> Int): String? {
        val buf = ByteArrayOutputStream()
        var matched = 0
        while (true) {
            val b = readByte()
            if (b < 0) {
                return if (buf.size() == 0) null else throw EOFException("connection closed inside headers")
            }
            buf.write(b)
            if (buf.size() > MAX_HEADER_BYTES) throw IOException("header block exceeds $MAX_HEADER_BYTES bytes")
            matched = when {
                (matched == 0 || matched == 2) && b == '\r'.code -> matched + 1
                (matched == 1 || matched == CRLF_CRLF_LEN - 1) && b == '\n'.code -> matched + 1
                b == '\r'.code -> 1
                else -> 0
            }
            if (matched == CRLF_CRLF_LEN) {
                val all = buf.toByteArray()
                return String(all, 0, all.size - CRLF_CRLF_LEN, Charsets.ISO_8859_1)
            }
        }
    }
}

internal fun readRawExact(input: InputStream, count: Int): ByteArray {
    val out = ByteArray(count)
    var got = 0
    while (got < count) {
        val n = input.read(out, got, count - got)
        if (n < 0) throw EOFException("stream closed after $got of $count bytes")
        got += n
    }
    return out
}

@Suppress("TooManyFunctions")
public class HapTransport(
    public val host: String,
    public val port: Int = DEFAULT_PORT,
    private val connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = READ_TIMEOUT_MS,
    private val random: SecureRandom = SecureRandom(),
) : AutoCloseable {

    private val lock = Any()
    private val cseq = AtomicInteger(0)
    private var socket: Socket? = null
    private var rawIn: InputStream? = null
    private var rawOut: OutputStream? = null
    private var cipher: HapCipherChannel? = null

    public val isOpen: Boolean get() = socket?.let { it.isConnected && !it.isClosed } == true

    public val localAddress: String
        get() = socket?.localAddress?.hostAddress ?: "127.0.0.1"

    public fun connect() {
        synchronized(lock) {
            if (isOpen) return
            val s = Socket()
            s.connect(InetSocketAddress(host, port), connectTimeoutMs)
            s.soTimeout = readTimeoutMs
            s.tcpNoDelay = true
            socket = s
            rawIn = s.getInputStream()
            rawOut = s.getOutputStream()
            cipher = null
            Diag.log(TAG, "dewidebug HAP TCP connected to $host:$port (local=${s.localAddress.hostAddress})")
        }
    }

    public fun enableEncryption(outputKey: ByteArray, inputKey: ByteArray) {
        synchronized(lock) {
            val input = checkNotNull(rawIn) { "transport not connected" }
            val output = checkNotNull(rawOut) { "transport not connected" }
            cipher = HapCipherChannel(input, output, outputKey, inputKey)
            Diag.log(TAG, "dewidebug HAP ChaCha20-Poly1305 transport encryption enabled for $host:$port")
        }
    }

    public fun exchange(
        method: String,
        uri: String,
        protocol: String = "RTSP/1.0",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray = ByteArray(0),
        includeCSeq: Boolean = protocol.startsWith("RTSP"),
    ): RtspResponse = synchronized(lock) {
        val input = rawIn ?: throw IOException("transport not connected")
        val output = rawOut ?: throw IOException("transport not connected")
        val allHeaders = LinkedHashMap<String, String>()
        if (includeCSeq && headers.keys.none { it.equals("CSeq", ignoreCase = true) }) {
            allHeaders["CSeq"] = cseq.incrementAndGet().toString()
        }
        allHeaders.putAll(headers)
        val wire = WireCodec.serializeRequest(method, uri, protocol, allHeaders, body)
        val ch = cipher
        if (ch != null) {
            ch.writeAll(wire)
            WireCodec.readResponse(ch::readByte, ch::readExact)
        } else {
            output.write(wire)
            output.flush()
            WireCodec.readResponse(input::read) { n -> readRawExact(input, n) }
        }
    }

    public fun pairVerify(credentials: HapCredentials): ByteArray {
        connect()
        val ephemeralPriv = ByteArray(KEY_BYTES).also(random::nextBytes)
        val ephemeralPub = AirPlayCrypto.x25519Base(ephemeralPriv)

        val (serverPub, shared, sessionKey) = verifyM1M2(credentials, ephemeralPriv, ephemeralPub)
        verifyM3M4(credentials, ephemeralPub, serverPub, sessionKey)

        val controlSalt = "Control-Salt".toByteArray(Charsets.US_ASCII)
        val outputKey = AirPlayCrypto.hkdfSha512(
            shared,
            controlSalt,
            "Control-Write-Encryption-Key".toByteArray(Charsets.US_ASCII),
            KEY_BYTES,
        )
        val inputKey = AirPlayCrypto.hkdfSha512(
            shared,
            controlSalt,
            "Control-Read-Encryption-Key".toByteArray(Charsets.US_ASCII),
            KEY_BYTES,
        )
        enableEncryption(outputKey, inputKey)
        Diag.log(TAG, "dewidebug HAP pair-verify succeeded with $host:$port")
        return shared
    }

    private fun verifyM1M2(
        credentials: HapCredentials,
        ephemeralPriv: ByteArray,
        ephemeralPub: ByteArray,
    ): Triple<ByteArray, ByteArray, ByteArray> {
        Diag.log(TAG, "dewidebug HAP pair-verify M1 -> $host:$port")
        val m1Body = Tlv8.encode(
            listOf(
                Tlv8.TAG_STATE to byteArrayOf(STATE_M1),
                Tlv8.TAG_PUBLIC_KEY to ephemeralPub,
            ),
        )
        val m2Resp = exchange("POST", "/pair-verify", protocol = "HTTP/1.1", headers = PAIRING_HEADERS, body = m1Body)
        check(m2Resp.statusCode in HTTP_OK) { "pair-verify M1 failed with HTTP ${m2Resp.statusCode}" }
        val m2 = Tlv8.decode(m2Resp.body)
        checkNoTlvError(m2, "pair-verify M2")
        val serverPub = requireNotNull(m2[Tlv8.TAG_PUBLIC_KEY]) { "pair-verify M2 missing PublicKey" }
        val encrypted2 = requireNotNull(m2[Tlv8.TAG_ENCRYPTED_DATA]) { "pair-verify M2 missing EncryptedData" }

        val shared = AirPlayCrypto.x25519(ephemeralPriv, serverPub)
        val sessionKey = AirPlayCrypto.hkdfSha512(
            ikm = shared,
            salt = "Pair-Verify-Encrypt-Salt".toByteArray(Charsets.US_ASCII),
            info = "Pair-Verify-Encrypt-Info".toByteArray(Charsets.US_ASCII),
            length = KEY_BYTES,
        )
        val plain2 = try {
            AirPlayCrypto.chacha20Poly1305Decrypt(
                sessionKey,
                "PV-Msg02".toByteArray(Charsets.US_ASCII),
                encrypted2,
            )
        } catch (e: GeneralSecurityException) {
            throw IOException("pair-verify M2 decryption failed", e)
        }
        val sub2 = Tlv8.decode(plain2)
        val serverId = requireNotNull(sub2[Tlv8.TAG_IDENTIFIER]) { "pair-verify M2 missing Identifier" }
        val serverSig = requireNotNull(sub2[Tlv8.TAG_SIGNATURE]) { "pair-verify M2 missing Signature" }
        check(serverId.contentEquals(credentials.atvId)) { "pair-verify M2 server identifier mismatch" }
        check(AirPlayCrypto.ed25519Verify(credentials.ltpk, serverPub + credentials.atvId + ephemeralPub, serverSig)) {
            "pair-verify M2 Ed25519 signature verification failed"
        }
        return Triple(serverPub, shared, sessionKey)
    }

    private fun verifyM3M4(
        credentials: HapCredentials,
        ephemeralPub: ByteArray,
        serverPub: ByteArray,
        sessionKey: ByteArray,
    ) {
        val clientSig = AirPlayCrypto.ed25519Sign(credentials.ltsk, ephemeralPub + credentials.clientId + serverPub)
        val sub3 = Tlv8.encode(
            listOf(
                Tlv8.TAG_IDENTIFIER to credentials.clientId,
                Tlv8.TAG_SIGNATURE to clientSig,
            ),
        )
        val encrypted3 = AirPlayCrypto.chacha20Poly1305Encrypt(
            sessionKey,
            "PV-Msg03".toByteArray(Charsets.US_ASCII),
            sub3,
        )
        Diag.log(TAG, "dewidebug HAP pair-verify M3 -> $host:$port")
        val m3Body = Tlv8.encode(
            listOf(
                Tlv8.TAG_STATE to byteArrayOf(STATE_M3),
                Tlv8.TAG_ENCRYPTED_DATA to encrypted3,
            ),
        )
        val m4Resp = exchange("POST", "/pair-verify", protocol = "HTTP/1.1", headers = PAIRING_HEADERS, body = m3Body)
        check(m4Resp.statusCode in HTTP_OK) { "pair-verify M3 failed with HTTP ${m4Resp.statusCode}" }
        checkNoTlvError(Tlv8.decode(m4Resp.body), "pair-verify M4")
    }

    override fun close() {
        synchronized(lock) {
            runCatching { socket?.close() }
            socket = null
            rawIn = null
            rawOut = null
            cipher = null
        }
    }

    public companion object {
        public const val DEFAULT_PORT: Int = 7000
        private const val TAG = "airplay-hap"
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val KEY_BYTES = 32
        private const val STATE_M1: Byte = 0x01
        private const val STATE_M3: Byte = 0x03
        private const val BYTE_MASK = 0xFF
        private const val HEX_RADIX = 16
        private val HTTP_OK = 200..299

        public val PAIRING_HEADERS: Map<String, String> = mapOf(
            "User-Agent" to "AirPlay/320.20",
            "Connection" to "keep-alive",
            "X-Apple-HKP" to "3",
            "Content-Type" to "application/octet-stream",
        )

        internal fun checkNoTlvError(tlv: Map<Int, ByteArray>, stage: String) {
            val err = tlv[Tlv8.TAG_ERROR] ?: return
            val code = err.firstOrNull()?.toInt()?.and(BYTE_MASK) ?: -1
            throw IOException("$stage returned HAP error code 0x${code.toString(HEX_RADIX)}")
        }
    }
}

public class HapEventChannel(
    private val host: String,
    private val eventPort: Int,
    private val sharedSecret: ByteArray,
    private val connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
    private val onCommand: (Map<String, Any>) -> Unit,
) : AutoCloseable {

    private val closed = AtomicBoolean(false)

    @Volatile private var socket: Socket? = null

    @Volatile private var readerThread: Thread? = null

    public fun start() {
        val connected = connectWithRetries()
        socket = connected
        val salt = "Events-Salt".toByteArray(Charsets.US_ASCII)
        val outputKey = AirPlayCrypto.hkdfSha512(
            sharedSecret,
            salt,
            "Events-Read-Encryption-Key".toByteArray(Charsets.US_ASCII),
            KEY_BYTES,
        )
        val inputKey = AirPlayCrypto.hkdfSha512(
            sharedSecret,
            salt,
            "Events-Write-Encryption-Key".toByteArray(Charsets.US_ASCII),
            KEY_BYTES,
        )
        val channel = HapCipherChannel(connected.getInputStream(), connected.getOutputStream(), outputKey, inputKey)
        Diag.log(TAG, "dewidebug HAP event channel connected to $host:$eventPort")
        readerThread = thread(name = "airplay-events-$host", isDaemon = true) { readLoop(channel) }
    }

    private fun connectWithRetries(): Socket {
        var lastError: IOException? = null
        repeat(CONNECT_RETRIES) { attempt ->
            try {
                val s = Socket()
                s.connect(InetSocketAddress(host, eventPort), connectTimeoutMs)
                s.tcpNoDelay = true
                return s
            } catch (e: IOException) {
                lastError = e
                Diag.log(
                    TAG,
                    "dewidebug HAP event channel attempt ${attempt + 1}/$CONNECT_RETRIES to $host:$eventPort " +
                        "failed: ${e.message}",
                )
                Thread.sleep(RETRY_DELAY_MS)
            }
        }
        throw lastError ?: IOException("could not connect to HAP event channel $host:$eventPort")
    }

    private fun readLoop(channel: HapCipherChannel) {
        try {
            while (!closed.get()) {
                val req = WireCodec.readRequest(channel::readByte, channel::readExact) ?: break
                val replyHeaders = linkedMapOf(
                    "Content-Length" to "0",
                    "Audio-Latency" to "0",
                    "Server" to "AirTunes/366.0",
                )
                req.headers["cseq"]?.let { replyHeaders["CSeq"] = it }
                val wireReply = WireCodec.serializeResponse("RTSP/1.0", HTTP_OK_CODE, "OK", replyHeaders, ByteArray(0))
                channel.writeAll(wireReply)
                if (req.uri == "/command" && req.body.isNotEmpty()) {
                    decodeVideoCommand(req.body)?.let(onCommand)
                }
            }
        } catch (e: IOException) {
            if (!closed.get()) {
                Diag.log(TAG, "dewidebug HAP event channel $host:$eventPort closed: ${e.message}")
            }
        }
    }

    override fun close() {
        closed.set(true)
        runCatching { socket?.close() }
        socket = null
    }

    public companion object {
        private const val TAG = "airplay-hap"
        private const val KEY_BYTES = 32
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val CONNECT_RETRIES = 5
        private const val RETRY_DELAY_MS = 200L
        private const val HTTP_OK_CODE = 200

        @Suppress("UNCHECKED_CAST")
        public fun decodeVideoCommand(body: ByteArray): Map<String, Any>? = runCatching {
            val outer = Bplist.decode(body) as? Map<String, Any> ?: return null
            val params = outer["params"] as? Map<String, Any> ?: return null
            val data = params["data"] as? ByteArray ?: return null
            Bplist.decode(data) as? Map<String, Any>
        }.getOrNull()
    }
}
