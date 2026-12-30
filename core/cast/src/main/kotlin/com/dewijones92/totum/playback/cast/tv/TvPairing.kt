package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.airplay.SrpServer
import java.security.SecureRandom

public sealed interface TvPairingShown {
    public data class Pin(val pin: String, val phone: String) : TvPairingShown

    public data class Paired(val phone: String) : TvPairingShown

    public data class TooManyTries(val phone: String, val waitS: Int) : TvPairingShown
}

internal sealed interface TvPairingAnswer {
    class Offer(val offer: TvPairingOffer) : TvPairingAnswer

    class Paired(val proof: TvPairingProof) : TvPairingAnswer

    class No(val no: TvNo) : TvPairingAnswer
}

public class TvPairing(
    private val tvId: () -> String,
    private val memory: TvMemory,
    private val clock: () -> Long = System::currentTimeMillis,
    private val whyNotNow: () -> TvRefusal? = { null },
    private val newPin: () -> String = ::randomPin,
    /** What a phone is called in the log, by its id and its name. */
    private val inLog: (id: String, name: String) -> String = { _, name -> "\"$name\"" },
    private val onShown: (TvPairingShown?) -> Unit,
) {
    private class Attempt(val id: String, val srp: SrpServer)

    private class Open(val phoneId: String, val phoneName: String, val pin: String) {
        var untilMs = 0L
        var attempt: Attempt? = null
    }

    private var open: Open? = null
    private var wrong = 0
    private var locks = 0
    private var lockedUntilMs = 0L
    private var noteUntilMs = 0L

    @Synchronized
    internal fun start(phoneId: String, phoneName: String): TvPairingAnswer {
        val now = clock()
        val current = open?.takeIf { now < it.untilMs }
        val refusal = when {
            now < lockedUntilMs -> TvNo(TvRefusal.WAIT.name, waitS = secondsLeft(now))
            current != null && current.phoneId != phoneId -> TvNo(TvRefusal.BUSY.name)
            else -> whyNotNow()?.let { TvNo(it.name) }
        }
        if (refusal != null) {
            Diag.log(TAG, "dewidebug pairing with ${inLog(phoneId, phoneName)} not started: $refusal")
            return TvPairingAnswer.No(refusal)
        }
        val next = current ?: Open(phoneId, phoneName, newPin())
        val attempt = Attempt(randomId(), SrpServer(next.pin))
        next.attempt = attempt
        next.untilMs = now + PIN_LASTS_MS
        open = next
        noteUntilMs = 0L
        val who = inLog(phoneId, phoneName)
        Diag.log(TAG, "dewidebug pairing with $who: the PIN is on the screen [wrong so far=$wrong]")
        onShown(TvPairingShown.Pin(next.pin, next.phoneName))
        return TvPairingAnswer.Offer(
            TvPairingOffer(attempt.id, TvWire.hex(attempt.srp.salt), TvWire.hex(attempt.srp.publicKeyBytes())),
        )
    }

    @Synchronized
    internal fun finish(
        attemptId: String,
        phoneKey: ByteArray,
        proof: ByteArray,
        visit: TvVisit? = null,
    ): TvPairingAnswer {
        val now = clock()
        val current = open?.takeIf { now < it.untilMs }
        val attempt = current?.attempt?.takeIf { it.id == attemptId }
        if (current == null || attempt == null) {
            Diag.log(TAG, "dewidebug a PIN came for a pairing that is not open any more")
            return TvPairingAnswer.No(TvNo(TvRefusal.TOO_LATE.name))
        }
        current.attempt = null
        val accepted = attempt.srp.judge(phoneKey, proof) ?: return refuse(current, now)
        val secret = TvKeys.secret(accepted.sessionKey, current.phoneId, tvId())
        val phone = PairedPhone(current.phoneId, current.phoneName, secret, visit)
        memory.keep(phone)
        open = null
        wrong = 0
        locks = 0
        note(TvPairingShown.Paired(current.phoneName), now + NOTE_LASTS_MS)
        val who = inLog(phone.id, phone.name)
        Diag.log(TAG, "dewidebug paired with $who (${phone.inLogs}) [visit=${visit != null}]")
        return TvPairingAnswer.Paired(TvPairingProof(TvWire.hex(accepted.proof)))
    }

    private fun refuse(current: Open, now: Long): TvPairingAnswer {
        wrong++
        val left = MAX_WRONG - wrong
        Diag.warn(TAG, "dewidebug a wrong PIN from ${inLog(current.phoneId, current.phoneName)}, $left left")
        if (left > 0) return TvPairingAnswer.No(TvNo(TvRefusal.WRONG_PIN.name, triesLeft = left))
        open = null
        wrong = 0
        val waitMs = (FIRST_WAIT_MS shl locks.coerceAtMost(MAX_DOUBLINGS)).coerceAtMost(LONGEST_WAIT_MS)
        locks++
        lockedUntilMs = now + waitMs
        val waitS = secondsLeft(now)
        note(TvPairingShown.TooManyTries(current.phoneName, waitS), lockedUntilMs)
        return TvPairingAnswer.No(TvNo(TvRefusal.WRONG_PIN.name, waitS = waitS))
    }

    private fun note(shown: TvPairingShown, untilMs: Long) {
        noteUntilMs = untilMs
        onShown(shown)
    }

    @Synchronized
    public fun tick() {
        val now = clock()
        val pinOver = open?.let { now >= it.untilMs } == true
        val noteOver = noteUntilMs != 0L && now >= noteUntilMs
        if (pinOver) open = null
        if (pinOver || noteOver) {
            noteUntilMs = 0L
            onShown(null)
        }
    }

    @Synchronized
    public fun cancel(): Boolean {
        val was = open != null || noteUntilMs != 0L
        open = null
        noteUntilMs = 0L
        if (was) onShown(null)
        return was
    }

    private fun secondsLeft(now: Long): Int = ((lockedUntilMs - now + MS_PER_S - 1) / MS_PER_S).toInt()

    internal companion object {
        private const val TAG = "tv-receiver"
        private const val MS_PER_S = 1_000L
        const val PIN_LASTS_MS = 120_000L
        const val NOTE_LASTS_MS = 4_000L
        const val MAX_WRONG = 3
        const val FIRST_WAIT_MS = 30_000L
        const val LONGEST_WAIT_MS = 600_000L
        private const val MAX_DOUBLINGS = 5
        private const val PINS = 1_000_000
        private const val PIN_DIGITS = 6
        private const val ID_BYTES = 16

        fun randomPin(): String = SecureRandom().nextInt(PINS).toString().padStart(PIN_DIGITS, '0')

        fun randomId(): String = TvWire.hex(ByteArray(ID_BYTES).also { SecureRandom().nextBytes(it) })
    }
}
