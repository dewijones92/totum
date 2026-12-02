package com.dewijones92.totum.playback.cast.airplay

import com.dewijones92.totum.common.Diag
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

public class HapPairingException(message: String, cause: Throwable? = null) : IOException(message, cause)

public class AirPlayPairingSession(
    private val host: String,
    private val port: Int = HapTransport.DEFAULT_PORT,
    connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
    readTimeoutMs: Int = READ_TIMEOUT_MS,
    private val random: SecureRandom = SecureRandom(),
) : AutoCloseable {

    private val transport = HapTransport(host, port, connectTimeoutMs, readTimeoutMs, random)

    @Volatile private var salt: ByteArray? = null

    @Volatile private var serverPublicKey: ByteArray? = null

    public fun begin() {
        transport.connect()
        Diag.log(TAG, "dewidebug HAP pair-pin-start -> $host:$port")
        val pinStart = transport.exchange(
            method = "POST",
            uri = "/pair-pin-start",
            protocol = "HTTP/1.1",
            headers = HapTransport.PAIRING_HEADERS,
        )
        if (pinStart.statusCode !in HTTP_OK && pinStart.statusCode != HTTP_NOT_FOUND) {
            throw HapPairingException("/pair-pin-start failed with HTTP ${pinStart.statusCode}")
        }

        Diag.log(TAG, "dewidebug HAP pair-setup M1 -> $host:$port")
        val m1Body = Tlv8.encode(
            listOf(
                Tlv8.TAG_METHOD to byteArrayOf(METHOD_PAIR_SETUP),
                Tlv8.TAG_STATE to byteArrayOf(STATE_M1),
            ),
        )
        val m2 = postSetup(m1Body, "pair-setup M2")
        salt = requireNotNull(m2[Tlv8.TAG_SALT]) { "pair-setup M2 missing Salt" }
        serverPublicKey = requireNotNull(m2[Tlv8.TAG_PUBLIC_KEY]) { "pair-setup M2 missing PublicKey" }
        Diag.log(TAG, "dewidebug HAP pair-setup M2 received from $host:$port (awaiting PIN)")
    }

    public fun finish(pin: String): HapCredentials {
        val currentSalt = checkNotNull(salt) { "begin() must be called before finish()" }
        val currentServerPub = checkNotNull(serverPublicKey) { "begin() must be called before finish()" }

        val srp = SrpClient(username = "Pair-Setup", pin = pin.trim())
        val proof = srp.processChallenge(currentSalt, currentServerPub)

        Diag.log(TAG, "dewidebug HAP pair-setup M3 -> $host:$port")
        val m3Body = Tlv8.encode(
            listOf(
                Tlv8.TAG_STATE to byteArrayOf(STATE_M3),
                Tlv8.TAG_PUBLIC_KEY to proof.clientPublicKey,
                Tlv8.TAG_PROOF to proof.clientProof,
            ),
        )
        val m4 = postSetup(m3Body, "pair-setup M4")
        val serverProof = requireNotNull(m4[Tlv8.TAG_PROOF]) { "pair-setup M4 missing server Proof" }
        if (!MessageDigest.isEqual(serverProof, proof.expectedServerProof)) {
            throw HapPairingException("pair-setup M4 server SRP proof mismatch (wrong PIN or MITM)")
        }
        return exchangeLongTermKeys(proof.sessionKey)
    }

    private fun exchangeLongTermKeys(srpSessionKey: ByteArray): HapCredentials {
        val authPriv = ByteArray(KEY_BYTES).also(random::nextBytes)
        val authPub = AirPlayCrypto.ed25519PublicKey(authPriv)
        val clientId = UUID.randomUUID().toString().uppercase().toByteArray(Charsets.US_ASCII)

        val iosDeviceX = AirPlayCrypto.hkdfSha512(
            ikm = srpSessionKey,
            salt = "Pair-Setup-Controller-Sign-Salt".toByteArray(Charsets.US_ASCII),
            info = "Pair-Setup-Controller-Sign-Info".toByteArray(Charsets.US_ASCII),
            length = KEY_BYTES,
        )
        val sessionKey = AirPlayCrypto.hkdfSha512(
            ikm = srpSessionKey,
            salt = "Pair-Setup-Encrypt-Salt".toByteArray(Charsets.US_ASCII),
            info = "Pair-Setup-Encrypt-Info".toByteArray(Charsets.US_ASCII),
            length = KEY_BYTES,
        )
        val sig = AirPlayCrypto.ed25519Sign(authPriv, iosDeviceX + clientId + authPub)
        val subTlv5 = Tlv8.encode(
            listOf(
                Tlv8.TAG_IDENTIFIER to clientId,
                Tlv8.TAG_PUBLIC_KEY to authPub,
                Tlv8.TAG_SIGNATURE to sig,
            ),
        )
        val enc5 = AirPlayCrypto.chacha20Poly1305Encrypt(
            sessionKey,
            "PS-Msg05".toByteArray(Charsets.US_ASCII),
            subTlv5,
        )

        Diag.log(TAG, "dewidebug HAP pair-setup M5 -> $host:$port")
        val m5Body = Tlv8.encode(
            listOf(
                Tlv8.TAG_STATE to byteArrayOf(STATE_M5),
                Tlv8.TAG_ENCRYPTED_DATA to enc5,
            ),
        )
        val m6 = postSetup(m5Body, "pair-setup M6")
        val enc6 = requireNotNull(m6[Tlv8.TAG_ENCRYPTED_DATA]) { "pair-setup M6 missing EncryptedData" }
        val plain6 = try {
            AirPlayCrypto.chacha20Poly1305Decrypt(
                sessionKey,
                "PS-Msg06".toByteArray(Charsets.US_ASCII),
                enc6,
            )
        } catch (e: GeneralSecurityException) {
            throw HapPairingException("pair-setup M6 decryption failed", e)
        }
        val sub6 = Tlv8.decode(plain6)
        val atvId = requireNotNull(sub6[Tlv8.TAG_IDENTIFIER]) { "pair-setup M6 missing accessory Identifier" }
        val ltpk = requireNotNull(sub6[Tlv8.TAG_PUBLIC_KEY]) { "pair-setup M6 missing accessory PublicKey" }
        verifyAccessorySignature(srpSessionKey, atvId, ltpk, sub6[Tlv8.TAG_SIGNATURE])
        Diag.log(TAG, "dewidebug HAP pair-setup M6 succeeded with $host:$port")
        return HapCredentials(ltpk = ltpk, ltsk = authPriv, atvId = atvId, clientId = clientId)
    }

    private fun verifyAccessorySignature(
        srpSessionKey: ByteArray,
        atvId: ByteArray,
        ltpk: ByteArray,
        serverSig: ByteArray?,
    ) {
        if (serverSig == null) return
        val accessoryX = AirPlayCrypto.hkdfSha512(
            ikm = srpSessionKey,
            salt = "Pair-Setup-Accessory-Sign-Salt".toByteArray(Charsets.US_ASCII),
            info = "Pair-Setup-Accessory-Sign-Info".toByteArray(Charsets.US_ASCII),
            length = KEY_BYTES,
        )
        check(AirPlayCrypto.ed25519Verify(ltpk, accessoryX + atvId + ltpk, serverSig)) {
            "pair-setup M6 accessory Ed25519 signature verification failed"
        }
    }

    private fun postSetup(body: ByteArray, stage: String): Map<Int, ByteArray> {
        val resp = transport.exchange(
            method = "POST",
            uri = "/pair-setup",
            protocol = "HTTP/1.1",
            headers = HapTransport.PAIRING_HEADERS,
            body = body,
        )
        if (resp.statusCode !in HTTP_OK) {
            throw HapPairingException("$stage failed with HTTP ${resp.statusCode}")
        }
        val tlv = Tlv8.decode(resp.body)
        HapTransport.checkNoTlvError(tlv, stage)
        return tlv
    }

    override fun close() {
        transport.close()
    }

    private companion object {
        const val TAG = "airplay-hap"
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 10_000
        const val KEY_BYTES = 32
        const val HTTP_NOT_FOUND = 404
        const val METHOD_PAIR_SETUP: Byte = 0x00
        const val STATE_M1: Byte = 0x01
        const val STATE_M3: Byte = 0x03
        const val STATE_M5: Byte = 0x05
        val HTTP_OK = 200..299
    }
}
