package com.dewijones92.totum.playback.cast.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvSealTest {
    private var now = 1_000_000L
    private val numbers = OneUseNumbers { now }
    private val seal = TvSeal(SECRET, SealedTo.THE_TV, SealedFor.HOME_KEY)

    private fun TvSeal.read(once: String, sealed: String): String = when (val opened = open(once, sealed, numbers)) {
        is Unsealed.Yes -> opened.text
        is Unsealed.No -> opened.name
    }

    @Test
    fun `what one side seals the other reads, whatever it says`() {
        listOf("", "a", "{\"key\":\"abc\"}", "Ünïcödé 🔑\n", "x".repeat(100_000)).forEach { text ->
            val once = numbers.give()
            assertEquals(text, seal.read(once, seal.seal(once, text)))
        }
    }

    @Test
    fun `nothing of the text shows, and the same text never looks the same`() {
        val once = numbers.give()
        val first = seal.seal(once, TEXT)

        assertFalse(TvWire.hex(TEXT.toByteArray()) in first)
        assertNotEquals(first, seal.seal(once, TEXT))
    }

    @Test
    fun `every changed byte is noticed, and the true message still counts afterwards`() {
        val once = numbers.give()
        val sealed = seal.seal(once, TEXT)

        sealed.indices.forEach { at ->
            val other = if (sealed[at] == '0') '1' else '0'
            assertEquals(FORGED, seal.read(once, sealed.replaceRange(at, at + 1, other.toString())))
        }
        assertEquals(TEXT, seal.read(once, sealed))
    }

    @Test
    fun `what is cut short, longer, empty or no message at all is refused`() {
        val once = numbers.give()
        val sealed = seal.seal(once, TEXT)
        val wrong = listOf(
            "",
            "zz",
            sealed.dropLast(1),
            sealed.dropLast(2),
            sealed.drop(2),
            sealed + "00",
            sealed.take(2 * TvSeal.NONCE_BYTES),
            "00".repeat(TvSeal.NONCE_BYTES + TvSeal.TAG_BYTES),
            "0".repeat(TvSeal.MOST_HEX + 2),
        )
        wrong.forEach { assertEquals(FORGED, seal.read(once, it)) }
    }

    @Test
    fun `a message counts once`() {
        val once = numbers.give()
        val sealed = seal.seal(once, TEXT)

        assertEquals(TEXT, seal.read(once, sealed))
        assertEquals(OLD, seal.read(once, sealed))
    }

    @Test
    fun `a message is no good under another number`() {
        val sealed = seal.seal(numbers.give(), TEXT)

        assertEquals(FORGED, seal.read(numbers.give(), sealed))
    }

    @Test
    fun `an old number, and one that was never given, are refused`() {
        val once = numbers.give()
        val sealed = seal.seal(once, TEXT)
        now += OneUseNumbers.LASTS_MS

        assertEquals(OLD, seal.read(once, sealed))
        assertEquals(OLD, seal.read("made-up", seal.seal("made-up", TEXT)))
    }

    @Test
    fun `a message that goes the other way is refused`() {
        val once = numbers.give()
        val toThePhone = TvSeal(SECRET, SealedTo.THE_PHONE, SealedFor.HOME_KEY)

        assertEquals(FORGED, seal.read(once, toThePhone.seal(once, TEXT)))
        assertEquals(FORGED, toThePhone.read(once, seal.seal(once, TEXT)))
    }

    @Test
    fun `every purpose, direction and number has a key of its own`() {
        val keys = SealedTo.entries.flatMap { to ->
            SealedFor.entries.flatMap { purpose ->
                listOf("1", "2").map { TvWire.hex(TvKeys.sealingKey(SECRET, to, purpose, it)) }
            }
        }

        assertEquals(keys.size, keys.toSet().size)
        assertEquals(SealedFor.entries.size, SealedFor.entries.map { it.word }.toSet().size)
        assertTrue(SealedFor.entries.none { ':' in it.word })
    }

    @Test
    fun `a pairing belongs to one phone and one TV`() {
        val names = listOf("phone" to "tv-a", "phone" to "tv-b", "other" to "tv-a", "phonet" to "v-a")
        val secrets = names.map { (phone, tv) -> TvKeys.secret(ByteArray(64), phone, tv) }

        assertEquals(names.size, secrets.toSet().size)
    }

    @Test
    fun `another pairing's message is refused`() {
        val once = numbers.give()
        val stranger = TvSeal("another secret", SealedTo.THE_TV, SealedFor.HOME_KEY)

        assertEquals(FORGED, seal.read(once, stranger.seal(once, TEXT)))
    }

    private companion object {
        const val SECRET = "0123456789abcdef"
        const val TEXT = "{\"address\":\"https://totum.example\",\"key\":\"k\"}"
        val FORGED = Unsealed.No.NOT_FROM_THE_PAIRED_ONE.name
        val OLD = Unsealed.No.USED_OR_TOO_OLD.name
    }
}
