package com.dewijones92.totum.playback.cast.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class AirPlayCryptoTest {

    private fun hex(s: String): ByteArray {
        val clean = s.replace(" ", "").replace("\n", "")
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    @Test
    fun `X25519 matches RFC 7748 section 5_2 and section 6_1 test vectors`() {
        // RFC 7748 Section 5.2 vector 1
        val scalar1 = hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4")
        val u1 = hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")
        val out1 = hex("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552")
        assertEquals(out1.toHex(), AirPlayCrypto.x25519(scalar1, u1).toHex())

        // RFC 7748 Section 5.2 vector 2
        val scalar2 = hex("4b66e9d4d1b4673c5ad22691957d6af5c11b6421e0ea01d42ca4169e7918ba0d")
        val u2 = hex("e5210f12786811d3f4b7959d0538ae2c31dbe7106fc03c3efc4cd549c715a493")
        val out2 = hex("95cbde9476e8907d7aade45cb4b873f88b595a68799fa152e6f8f7647aac7957")
        assertEquals(out2.toHex(), AirPlayCrypto.x25519(scalar2, u2).toHex())

        // RFC 7748 Section 6.1 Diffie-Hellman key exchange
        val alicePriv = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val alicePubExpected = hex("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a")
        val bobPriv = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        val bobPubExpected = hex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")
        val sharedExpected = hex("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742")

        val alicePub = AirPlayCrypto.x25519Base(alicePriv)
        val bobPub = AirPlayCrypto.x25519Base(bobPriv)
        assertEquals(alicePubExpected.toHex(), alicePub.toHex())
        assertEquals(bobPubExpected.toHex(), bobPub.toHex())
        assertEquals(sharedExpected.toHex(), AirPlayCrypto.x25519(alicePriv, bobPub).toHex())
        assertEquals(sharedExpected.toHex(), AirPlayCrypto.x25519(bobPriv, alicePub).toHex())
    }

    @Test
    fun `Ed25519 matches RFC 8032 section 7_1 official test vectors 1, 2, and 3`() {
        // TEST 1: empty message
        val seed1 = hex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
        val pub1 = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        val sig1 = hex(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
        )
        assertEquals(pub1.toHex(), AirPlayCrypto.ed25519PublicKey(seed1).toHex())
        assertEquals(sig1.toHex(), AirPlayCrypto.ed25519Sign(seed1, ByteArray(0)).toHex())
        assertTrue(AirPlayCrypto.ed25519Verify(pub1, ByteArray(0), sig1))
        assertFalse(AirPlayCrypto.ed25519Verify(pub1, byteArrayOf(0x00), sig1))

        // TEST 2: 1-byte message 0x72
        val seed2 = hex("4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb")
        val pub2 = hex("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c")
        val msg2 = hex("72")
        val sig2 = hex(
            "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da" +
                "085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00",
        )
        assertEquals(pub2.toHex(), AirPlayCrypto.ed25519PublicKey(seed2).toHex())
        assertEquals(sig2.toHex(), AirPlayCrypto.ed25519Sign(seed2, msg2).toHex())
        assertTrue(AirPlayCrypto.ed25519Verify(pub2, msg2, sig2))

        // TEST 3: 2-byte message 0xaf82
        val seed3 = hex("c5aa8df43f9f837bedb7442f31dcb7b166d38535076f094b85ce3a2e0b4458f7")
        val pub3 = hex("fc51cd8e6218a1a38da47ed00230f0580816ed13ba3303ac5deb911548908025")
        val msg3 = hex("af82")
        val sig3 = hex(
            "6291d657deec24024827e69c3abe01a30ce548a284743a445e3680d7db5ac3ac" +
                "18ff9b538d16f290ae67f760984dc6594a7c15e9716ed28dc027beceea1ec40a",
        )
        assertEquals(pub3.toHex(), AirPlayCrypto.ed25519PublicKey(seed3).toHex())
        assertEquals(sig3.toHex(), AirPlayCrypto.ed25519Sign(seed3, msg3).toHex())
        assertTrue(AirPlayCrypto.ed25519Verify(pub3, msg3, sig3))
        val badSig = sig3.copyOf().apply { this[63] = (this[63].toInt() xor 1).toByte() }
        assertFalse(AirPlayCrypto.ed25519Verify(pub3, msg3, badSig))
    }

    @Test
    fun `ChaCha20-Poly1305 encrypts and decrypts with HAP 8-byte nonce and AAD`() {
        val key = ByteArray(32) { (it + 1).toByte() }
        val nonce = "PS-Msg05".toByteArray(Charsets.US_ASCII)
        val aad = byteArrayOf(0x0B, 0x00)
        val plaintext = "hello-hap!!".toByteArray(Charsets.UTF_8)

        val sealed = AirPlayCrypto.chacha20Poly1305Encrypt(key, nonce, plaintext, aad)
        assertEquals(plaintext.size + 16, sealed.size)
        val opened = AirPlayCrypto.chacha20Poly1305Decrypt(key, nonce, sealed, aad)
        assertArrayEquals(plaintext, opened)
    }

    @Test
    fun `HKDF-SHA-512 derives distinct deterministic keys per salt and info`() {
        val ikm = ByteArray(32) { 0x42 }
        val k1 = AirPlayCrypto.hkdfSha512(
            ikm,
            "Control-Salt".toByteArray(),
            "Control-Write-Encryption-Key".toByteArray(),
            32,
        )
        val k2 = AirPlayCrypto.hkdfSha512(
            ikm,
            "Control-Salt".toByteArray(),
            "Control-Read-Encryption-Key".toByteArray(),
            32,
        )
        assertEquals(32, k1.size)
        assertEquals(32, k2.size)
        assertFalse(k1.contentEquals(k2))
    }

    @Test
    fun `SRP-6a client matches an independent server verifier and rejects wrong PIN`() {
        val pin = "4829"
        val salt = hex("0102030405060708090a0b0c0d0e0f10")
        val serverPriv = BigInteger(1, hex("11223344556677889900aabbccddeeff11223344556677889900aabbccddeeff"))

        val innerHash = AirPlayCrypto.sha512("Pair-Setup:$pin".toByteArray(Charsets.UTF_8))
        val x = BigInteger(1, AirPlayCrypto.sha512(salt, innerHash))
        val verifier = SrpClient.G.modPow(x, SrpClient.N)
        val serverPub = SrpClient.K_MULTIPLIER.multiply(verifier)
            .add(SrpClient.G.modPow(serverPriv, SrpClient.N)).mod(SrpClient.N)
        val serverPubBytes = SrpClient.toMinimalUnsigned(serverPub)

        val client = SrpClient(pin = pin, privateKeyBytes = hex("aabbccddeeff00112233445566778899"))
        val res = client.processChallenge(salt, serverPubBytes)

        // Independent server computation
        val aInt = BigInteger(1, res.clientPublicKey)
        val u = BigInteger(1, AirPlayCrypto.sha512(SrpClient.padToN(aInt), SrpClient.padToN(serverPub)))
        val serverS = aInt.multiply(verifier.modPow(u, SrpClient.N)).mod(SrpClient.N).modPow(serverPriv, SrpClient.N)
        val serverKey = AirPlayCrypto.sha512(SrpClient.toMinimalUnsigned(serverS))
        val hN = AirPlayCrypto.sha512(SrpClient.N_BYTES)
        val hG = AirPlayCrypto.sha512(SrpClient.toMinimalUnsigned(SrpClient.G))
        val hXor = ByteArray(hN.size) { i -> (hN[i].toInt() xor hG[i].toInt()).toByte() }
        val hI = AirPlayCrypto.sha512("Pair-Setup".toByteArray(Charsets.UTF_8))
        val expectedM1 = AirPlayCrypto.sha512(hXor, hI, salt, res.clientPublicKey, serverPubBytes, serverKey)
        val expectedM2 = AirPlayCrypto.sha512(res.clientPublicKey, expectedM1, serverKey)

        assertArrayEquals(serverKey, res.sessionKey)
        assertArrayEquals(expectedM1, res.clientProof)
        assertArrayEquals(expectedM2, res.expectedServerProof)

        // Wrong PIN produces mismatching proof
        val wrong = SrpClient(pin = "0000", privateKeyBytes = hex("aabbccddeeff00112233445566778899"))
            .processChallenge(salt, serverPubBytes)
        assertFalse(expectedM1.contentEquals(wrong.clientProof))
    }
}
