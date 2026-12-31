package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.ScreenListeners
import com.dewijones92.totum.playback.cast.ScreenWords
import com.dewijones92.totum.playback.cast.control.ScreenControl
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

public class PhoneForTvs(
    public val link: ScreenLink,
    public val guests: TvGuests,
    clock: () -> Long = System::currentTimeMillis,
    internal val screenPort: () -> ScreenPort,
) {
    public val listeners: ScreenListeners = ScreenListeners(
        link,
        TAG,
        ScreenWords(closed = "Totum TV was closed on the TV", silent = "the TV stopped answering"),
        clock,
    )

    internal companion object {
        const val TAG = "tv-receiver"
    }
}

public sealed interface ScreenPort {
    public data class At(val port: Int) : ScreenPort

    public data class None(val why: String) : ScreenPort
}

public class TotumTvControl private constructor(
    private val tvId: String,
    private val calls: TvCalls,
    private val paired: PairedTvs,
    private val phone: PhoneForTvs,
    private val helloWithinMs: Long,
    private val there: ScreenControl,
) : TvOnALink(there) {

    public constructor(
        tvId: String,
        calls: TvCalls,
        paired: PairedTvs,
        phone: PhoneForTvs,
        helloWithinMs: Long = HELLO_WITHIN_MS,
    ) : this(
        tvId,
        calls,
        paired,
        phone,
        helloWithinMs,
        ScreenControl(tvId, phone.link, phone.listeners, PhoneForTvs.TAG, wordsFor = { wordsFor(TvFailure.read(it)) }),
    )

    @Volatile private var key: String? = null

    @Volatile private var sweeps: ScheduledExecutorService? = null

    @Volatile override var whyUnreachable: String? = null
        private set

    override var onLost: (reason: String) -> Unit = {}

    init {
        there.onLost = { reason ->
            letGo()
            onLost(reason)
        }
    }

    override val playsOnlyFromThePhone: Boolean get() = true

    override suspend fun reachable(): Boolean {
        val refusal = come()
        whyUnreachable = refusal
        if (refusal != null) {
            phone.guests.sendAway(key)
            return false
        }
        there.listening()
        sweeps?.shutdownNow()
        sweeps = Executors.newSingleThreadScheduledExecutor { Thread(it, "tv-sweep").apply { isDaemon = true } }.apply {
            val every = ScreenListeners.SWEEP_MS
            scheduleWithFixedDelay({ runCatching { phone.listeners.sweep() } }, every, every, TimeUnit.MILLISECONDS)
        }
        return true
    }

    override fun release() {
        there.release()
        letGo()
    }

    private fun letGo() {
        sweeps?.shutdown()
        sweeps = null
        phone.guests.sendAway(key)
    }

    private fun come(): String? {
        val secret = paired.secretFor(tvId) ?: return notPaired
        val port = when (val given = phone.screenPort()) {
            is ScreenPort.At -> given.port
            is ScreenPort.None -> return given.why
        }
        val before = phone.link.screen(tvId)?.tab
        val whose = paired.choiceFor(tvId)
        val said = calls.invite(paired.phoneId, secret, port, whose) {
            key = it
            phone.guests.expect(tvId, it)
        }
        return when (said) {
            is TvAnswer.Yes -> {
                paired.heard(tvId, whose)
                if (saysHello(before)) null else noHello
            }
            is TvAnswer.No -> {
                if (said.why == TvRefusal.NOT_PAIRED) paired.forget(tvId)
                wordsFor(said)
            }
            is TvAnswer.Silent -> SILENT
        }
    }

    private fun saysHello(before: String?): Boolean {
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(helloWithinMs)
        while (System.nanoTime() < until) {
            val now = phone.link.screen(tvId)
            if (now != null && now.tab != before) {
                val plays = now.canPlay?.onTheWire() ?: "not said"
                Diag.log(
                    TAG,
                    "dewidebug \"${now.name}\" is here [codecs=${now.codecs} height=${now.height} plays=$plays]",
                )
                return true
            }
            Thread.sleep(LOOK_AGAIN_MS)
        }
        return false
    }

    public companion object {
        private const val TAG = PhoneForTvs.TAG
        private const val HELLO_WITHIN_MS = 4_000L
        private const val LOOK_AGAIN_MS = 50L
        public const val SILENT: String = "it does not answer. Open Totum TV on the TV, and try again"

        private const val NOTHING_GETS_THROUGH: String = "it is on this Wi-Fi, but nothing gets through to it. " +
            "This Wi-Fi keeps devices apart, as guest networks do, or the TV was just switched off"

        private val here get() = DeviceWord.thisDevice
        private val notPaired get() = "$here is not paired with it. Tap it again, and type the PIN it shows"
        private val clockBehind get() =
            "the date and time on the TV are wrong. Set them there, or forget $here in the settings of Totum TV"
        private val noHello get() = "it could not reach $here. Are both on the same Wi-Fi?"

        public fun wordsFor(no: TvAnswer.No): String = when (no.why) {
            TvRefusal.NOT_PAIRED -> notPaired
            TvRefusal.WRONG_PIN -> if (no.waitS > 0) tooMany(no.waitS) else "that is not the TV's PIN"
            TvRefusal.WAIT -> tooMany(no.waitS)
            TvRefusal.BUSY -> "the TV is busy with another phone, or it is playing something"
            TvRefusal.TOO_LATE -> "that took too long. Try again"
            TvRefusal.NOT_ON_SCREEN -> "it shows a PIN only while Totum TV is open. Open it on the TV, and try again"
            TvRefusal.TV_TOO_OLD -> "Totum TV is too old there for $here. Update it on the TV, and try again"
            TvRefusal.PHONE_TOO_OLD -> "it needs a newer Totum on $here. Update Totum here, and try again"
            TvRefusal.CLOCK_BEHIND -> clockBehind
            TvRefusal.NOT_UNDERSTOOD -> "it did not understand $here. Is Totum up to date on both?"
        }

        /** [isHeard]: the TV announces itself on this network right now, and is not only remembered. */
        public fun wordsFor(silent: TvAnswer.Silent, isHeard: Boolean): String =
            if (isHeard && silent.outOfReach) NOTHING_GETS_THROUGH else SILENT

        private fun tooMany(waitS: Int) = "too many wrong PINs. Try again in $waitS seconds"

        public fun wordsFor(failure: TvFailure): WhyItFailed = failure.whyItFailed(TvTeller.THE_PHONE)
    }
}
