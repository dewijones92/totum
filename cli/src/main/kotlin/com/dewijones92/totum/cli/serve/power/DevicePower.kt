package com.dewijones92.totum.cli.serve.power

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetPower
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

internal interface DevicePower {
    val power: TargetPower
    val failure: String?
    val note: String?
    val sentWake: Boolean
    val startsApp: Boolean
    val canSwitchOff: Boolean
    val alsoWakes: String? get() = null

    /** The id of the device whose screen this one is shown on. */
    val shownOn: String? get() = null

    suspend fun refresh()

    suspend fun answersNow(): Boolean

    suspend fun signOfLife(): String?

    fun markAsleep()

    suspend fun ensureAwake(): Boolean

    suspend fun switchOff(): OffAnswer

    /** Counts the switch offs that wait for a wake, which then waits no longer for the device to come on. */
    fun offWaits(waits: Boolean) = Unit

    fun watch(everyMs: Long = WATCH_MS)

    fun usedWhile(playingOrPaused: () -> Boolean) = Unit

    companion object {
        const val WATCH_MS = 5_000L
    }
}

internal interface WakeStep {
    val name: String
    val note: String? get() = null
    val repeatsEveryMs: Long? get() = null
    val startsAfterMs: Long get() = 0L

    /** What sleeps now and would be woken by this step. */
    val wakes: String? get() = null

    suspend fun run(): Boolean
}

/** Runs one step at a time. One that fails or throws ends nothing. */
private class StepRunner(private val label: String, private val tell: (String) -> Unit) {
    @Suppress("TooGenericExceptionCaught")
    suspend fun run(step: WakeStep, why: String) {
        step.note?.let(tell)
        val ok = try {
            step.run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Diag.warn("cast-target", "$label: ${step.name} threw during $why", e)
            false
        }
        if (!ok) Diag.warn("cast-target", "$label: ${step.name} did not succeed during $why")
    }
}

/** The steps of one wake, each when its time has come, and again as often as it asks for. */
private class WakeRound(
    private val label: String,
    private val steps: List<WakeStep>,
    private val runner: StepRunner,
    private val clock: () -> Long,
    private val evidence: () -> String?,
) {
    val startedAt = clock()
    private val lastRun = LongArray(steps.size) { startedAt }
    private val begun = BooleanArray(steps.size) { steps[it].startsAfterMs <= 0 }

    suspend fun begin() = steps.forEachIndexed { index, step -> if (begun[index]) runner.run(step, "the wake") }

    suspend fun runWhatIsDue() = steps.forEachIndexed { index, step ->
        if (!begun[index]) {
            if (clock() - startedAt >= step.startsAfterMs) {
                begun[index] = true
                lastRun[index] = clock()
                Diag.log(
                    "cast-target",
                    "$label: silent ${lastRun[index] - startedAt}ms after the wake, now trying ${step.name}" +
                        evidence()?.let { " [$it]" }.orEmpty(),
                )
                runner.run(step, "the wake")
            }
            return@forEachIndexed
        }
        val every = step.repeatsEveryMs ?: return@forEachIndexed
        if (clock() - lastRun[index] >= every) {
            lastRun[index] = clock()
            Diag.log(
                "cast-target",
                "$label: silent ${lastRun[index] - startedAt}ms after the wake, repeating ${step.name}",
            )
            runner.run(step, "a repeat")
        }
    }
}

internal class SteppedPower(
    private val label: String,
    private val wakeSteps: List<WakeStep>,
    private val answers: suspend () -> Boolean,
    private val wakeFailed: String,
    private val readySteps: List<WakeStep> = emptyList(),
    private val off: PowerOff? = null,
    override val startsApp: Boolean = false,
    override val shownOn: String? = null,
    private val evidence: () -> String? = { null },
    private val signsOfLife: suspend () -> String? = { null },
    private val unsure: () -> Boolean = { false },
    private val timeoutMs: Long = WAKE_TIMEOUT_MS,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val clock: () -> Long = System::currentTimeMillis,
    phones: PhoneLooks = PhoneLooks(),
) : DevicePower {
    @Volatile override var power: TargetPower = TargetPower.ON
        private set

    @Volatile override var failure: String? = null
        private set

    @Volatile override var note: String? = null
        private set

    @Volatile override var sentWake: Boolean = false
        private set

    override val canSwitchOff: Boolean get() = off?.available == true

    override val alsoWakes: String? get() = readySteps.firstNotNullOfOrNull { it.wakes }

    private val lock = Mutex()
    private val runner = StepRunner(label) { note = it }
    private val watching = AtomicBoolean(false)
    private val pace = WatchPace(label, phones)

    @Volatile private var offSettledUntil = 0L

    @Volatile private var holding = false

    /** When a wake was sent that the device has not answered yet. */
    private var wakeSentAt: Long? = null

    private val offsWaiting = AtomicInteger(0)

    override suspend fun refresh() {
        if (!lock.tryLock()) return
        try {
            val answered = answers()
            if (!answered && unsure()) {
                if (!holding) {
                    Diag.log(
                        "cast-target",
                        "$label: power check unsure" + evidence()?.let { " [$it]" }.orEmpty() +
                            "; keeping ${power.name} until it is answered or its cast port goes silent",
                    )
                }
                holding = true
                return
            }
            holding = false
            val settling = answered && clock() < offSettledUntil
            val next = if (answered && !settling) TargetPower.ON else TargetPower.ASLEEP
            if (settling) Diag.log("cast-target", "$label: still answering, but it was switched off just now; ASLEEP")
            if (next != power) {
                Diag.log(
                    "cast-target",
                    "$label: ${power.name} -> ${next.name} (power check)" + evidence()?.let { " [$it]" }.orEmpty(),
                )
            }
            power = next
        } finally {
            lock.unlock()
        }
    }

    override suspend fun answersNow(): Boolean = answers()

    override suspend fun signOfLife(): String? = signsOfLife()

    private suspend fun answersAwake(): Boolean {
        if (!answers()) return false
        if (clock() >= offSettledUntil) return true
        Diag.log("cast-target", "$label: still answering, but it was switched off just now; not counted as awake")
        return false
    }

    override fun markAsleep() {
        if (power == TargetPower.ASLEEP) return
        if (power == TargetPower.WAKING) {
            Diag.log("cast-target", "$label: a lost connection did not make it ASLEEP, because a wake is in progress")
            return
        }
        Diag.log("cast-target", "$label: ${power.name} -> ASLEEP (its connection was lost)")
        power = TargetPower.ASLEEP
    }

    override suspend fun ensureAwake(): Boolean = lock.withLock {
        sentWake = false
        note = null
        if (answersAwake()) {
            power = TargetPower.ON
            failure = null
            runReady()
            return@withLock true
        }
        withoutWaiting()?.let { return@withLock it }
        power = TargetPower.WAKING
        failure = null
        val round = WakeRound(label, wakeSteps, runner, clock, evidence)
        val startedAt = round.startedAt
        Diag.log(
            "cast-target",
            "$label: not answering, waking it (" + wakeSteps.joinToString {
                it.name + if (it.startsAfterMs > 0) " after ${it.startsAfterMs}ms of silence" else ""
            } + ")" + evidence()?.let { " [$it]" }.orEmpty(),
        )
        sentWake = true
        wakeSentAt = startedAt
        round.begin()
        while (clock() - startedAt < timeoutMs) {
            pause(POLL_MS)
            if (offsWaiting.get() > 0) {
                Diag.log("cast-target", "$label: a switch off came ${clock() - startedAt}ms after the wake")
                return@withLock false
            }
            if (answersAwake()) {
                power = TargetPower.ON
                note = null
                wakeSentAt = null
                Diag.log(
                    "cast-target",
                    "$label: answered ${clock() - startedAt}ms after the wake" + evidence()?.let { " [$it]" }.orEmpty(),
                )
                runReady()
                return@withLock true
            }
            round.runWhatIsDue()
        }
        power = TargetPower.ASLEEP
        note = null
        failure = wakeFailed
        Diag.warn("cast-target", "$label: did not answer within ${timeoutMs}ms of the wake; $failure")
        false
    }

    override fun offWaits(waits: Boolean) {
        offsWaiting.addAndGet(if (waits) 1 else -1)
        off?.offWaits(waits)
    }

    override suspend fun switchOff(): OffAnswer {
        offWaits(true)
        return try {
            lock.withLock {
                val way = off?.takeIf { it.available }
                if (way != null) letTheWakeArrive()
                Diag.log("cast-target", "$label: switching it off (${way?.name ?: "there is no way to do it"})")
                val answer = way?.run() ?: OffAnswer.NO_WAY
                if (answer == OffAnswer.Off) {
                    power = TargetPower.ASLEEP
                    offSettledUntil = clock() + OFF_SETTLE_MS
                } else if (power != TargetPower.ON && way != null) {
                    // It was read before the wake, and the device may have come on since.
                    power = if (answers() || unsure()) TargetPower.ON else TargetPower.ASLEEP
                }
                Diag.log("cast-target", "$label: switch off answered $answer; power is ${power.name}")
                answer
            }
        } finally {
            offWaits(false)
        }
    }

    /** A TV that was sent a wake still says it is off for some seconds, and then comes on. */
    private suspend fun letTheWakeArrive() {
        val sentAt = wakeSentAt ?: return
        while (clock() - sentAt < WAKE_ARRIVES_MS && !answers() && !unsure()) pause(POLL_MS)
        Diag.log("cast-target", "$label: a wake was sent ${clock() - sentAt}ms before this switch off")
        wakeSentAt = null
    }

    override fun watch(everyMs: Long) {
        if (!watching.compareAndSet(false, true)) return
        thread(name = "device-power-$label", isDaemon = true) {
            while (true) {
                runCatching { runBlocking { refresh() } }
                    .onFailure { Diag.warn("cast-target", "$label: power check failed", it) }
                pace.rest(everyMs)
            }
        }
    }

    override fun usedWhile(playingOrPaused: () -> Boolean) {
        pace.inUse = playingOrPaused
    }

    private suspend fun withoutWaiting(): Boolean? {
        if (unsure()) return sendImmediateWakeAndGoOn()
        if (wakeSteps.isNotEmpty()) return null
        power = TargetPower.ASLEEP
        Diag.log("cast-target", "$label: not answering and Totum has no way to wake it, so nothing was tried")
        return true
    }

    private suspend fun sendImmediateWakeAndGoOn(): Boolean {
        val immediate = wakeSteps.filter { it.startsAfterMs <= 0 }
        val sending = if (immediate.isEmpty()) "no wake is sent" else "sending ${immediate.joinToString { it.name }}"
        Diag.log(
            "cast-target",
            "$label: webOS could not be asked but the device may be on (unknown, maybe on)" +
                evidence()?.let { " [$it]" }.orEmpty() +
                "; $sending (harmless to a device that is on) and connecting at once, without waiting for webOS",
        )
        immediate.forEach { runner.run(it, "the wake") }
        sentWake = immediate.isNotEmpty()
        if (sentWake) wakeSentAt = clock()
        return true
    }

    private suspend fun runReady() {
        readySteps.forEach { step -> runner.run(step, "getting it ready") }
        note = null
    }

    internal companion object {
        const val WAKE_TIMEOUT_MS = 25_000L
        const val POLL_MS = 1_000L
        const val OFF_SETTLE_MS = 10_000L
        const val WAKE_ARRIVES_MS = 20_000L
    }
}
