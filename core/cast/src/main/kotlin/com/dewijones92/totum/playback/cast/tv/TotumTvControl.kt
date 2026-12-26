package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.ScreenListeners
import com.dewijones92.totum.playback.cast.ScreenWords
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.ScreenControl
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
) : CastControl by there {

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

    override val playsOnlyFromThePhone: Boolean get() = true

    override val showsStills: Boolean get() = false

    override suspend fun reachable(): Boolean {
        val refusal = come()
        whyUnreachable = refusal
        if (refusal != null) {
            phone.guests.sendAway(key)
            return false
        }
        there.listening()
        sweeps = Executors.newSingleThreadScheduledExecutor { Thread(it, "tv-sweep").apply { isDaemon = true } }.apply {
            val every = ScreenListeners.SWEEP_MS
            scheduleWithFixedDelay({ runCatching { phone.listeners.sweep() } }, every, every, TimeUnit.MILLISECONDS)
        }
        return true
    }

    override fun release() {
        sweeps?.shutdownNow()
        sweeps = null
        there.release()
        phone.guests.sendAway(key)
    }

    private fun come(): String? {
        val secret = paired.secretFor(tvId) ?: return NOT_PAIRED
        val port = when (val given = phone.screenPort()) {
            is ScreenPort.At -> given.port
            is ScreenPort.None -> return given.why
        }
        val before = phone.link.screen(tvId)?.tab
        val said = calls.invite(paired.phoneId, secret, port) {
            key = it
            phone.guests.expect(tvId, it)
        }
        return when (said) {
            is TvAnswer.Yes -> if (saysHello(before)) null else NO_HELLO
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
                Diag.log(TAG, "dewidebug \"${now.name}\" is here [codecs=${now.codecs} height=${now.height}]")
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
        private const val NOT_PAIRED = "this phone is not paired with it. Tap it again, and type the PIN it shows"
        private const val NO_HELLO = "it could not reach this phone. Are both on the same Wi-Fi?"
        public const val SILENT: String = "it does not answer. Open Totum TV on the TV, and try again"

        public fun wordsFor(no: TvAnswer.No): String = when (no.why) {
            TvRefusal.NOT_PAIRED -> NOT_PAIRED
            TvRefusal.WRONG_PIN -> if (no.waitS > 0) tooMany(no.waitS) else "that is not the TV's PIN"
            TvRefusal.WAIT -> tooMany(no.waitS)
            TvRefusal.BUSY -> "the TV is busy with another phone, or it is playing something"
            TvRefusal.TOO_LATE -> "that took too long. Try again"
            TvRefusal.NOT_ON_SCREEN -> "it shows a PIN only while Totum TV is open. Open it on the TV, and try again"
            TvRefusal.TV_TOO_OLD -> "Totum TV is too old there for this phone. Update it on the TV, and try again"
            TvRefusal.PHONE_TOO_OLD -> "it needs a newer Totum on this phone. Update Totum here, and try again"
            TvRefusal.NOT_UNDERSTOOD -> "it did not understand this phone. Is Totum up to date on both?"
        }

        private fun tooMany(waitS: Int) = "too many wrong PINs. Try again in $waitS seconds"

        public fun wordsFor(failure: TvFailure): String = when (failure.kind) {
            TvFailure.Kind.PICTURE -> "the TV cannot show this picture"
            TvFailure.Kind.SOUND -> "the TV cannot play this sound"
            TvFailure.Kind.NOT_REACHED -> "the TV could not fetch it from this phone"
            TvFailure.Kind.NOT_FROM_THE_PHONE -> "Totum TV only plays what comes from this phone"
            TvFailure.Kind.NOT_ON_SCREEN -> "Totum TV is not on the TV's screen. Open it there, and try again"
            TvFailure.Kind.OTHER -> "the TV could not play it"
        }
    }
}
