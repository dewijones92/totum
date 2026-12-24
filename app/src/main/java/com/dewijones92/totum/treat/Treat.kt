package com.dewijones92.totum.treat

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.TargetSleepAsk
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking
import com.dewijones92.totum.pins.Pin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface TreatContentResult {
    data class Found(val content: TreatContent) : TreatContentResult
    data class Failed(val why: String) : TreatContentResult
}

sealed interface TreatFailure {
    val detail: String

    data class PlaylistGone(val key: String?) : TreatFailure {
        override val detail: String get() = "the chosen treat $key is no longer pinned"
    }

    data class NothingToPlay(val title: String, val why: String) : TreatFailure {
        override val detail: String get() = "\"$title\" has nothing to play: $why"
    }

    data class TvNotFound(val tv: String, val seen: List<String>) : TreatFailure {
        override val detail: String get() = "$tv is not listed by the home server (seen: ${seen.joinToString()})"
    }

    data class WontTake(val tv: String, val why: String) : TreatFailure {
        override val detail: String get() = "$tv would not play it: $why"
    }

    data class NoClearAnswer(val tv: String, val why: String) : TreatFailure {
        override val detail: String get() = "no clear answer about $tv ($why), still looking"
    }

    data class TimerNotSet(val tv: String, val why: String) : TreatFailure {
        override val detail: String get() = "the timer on $tv could not be set ($why), so playback was stopped"
    }
}

sealed interface TreatStatus {
    data object NotSetUp : TreatStatus
    data object Ready : TreatStatus
    data class Starting(val title: String, val tv: String) : TreatStatus
    data class On(
        val title: String,
        val tv: String,
        val endsAtMs: Long,
        val end: TreatEnd,
        val fellBack: Boolean,
    ) : TreatStatus
    data class Failed(val failure: TreatFailure) : TreatStatus
}

interface TreatNotice {
    fun on(title: String, tv: String, endsAtMs: Long)

    fun off(why: String)

    companion object {
        val NONE = object : TreatNotice {
            override fun on(title: String, tv: String, endsAtMs: Long) = Unit

            override fun off(why: String) = Unit
        }
    }
}

@Suppress("LongParameterList")
class TreatPorts(
    val targets: StateFlow<List<TargetState>>,
    val fadeSeconds: () -> Int,
    val content: suspend (Pin) -> TreatContentResult,
    val play: suspend (targetId: String, content: TreatContent, ask: TargetSleepAsk) -> HomeAnswer<TargetState>,
    val look: suspend (targetId: String) -> TreatLook,
    val awaitStarted: suspend (targetId: String) -> TargetState?,
    val arm: suspend (targetId: String, ask: TargetSleepAsk) -> HomeAnswer<TargetState>,
    val stopNow: suspend (targetId: String) -> HomeAnswer<TargetState>,
    val subject: (title: String, tv: String) -> String,
    val detail: (minutesLeft: Int, end: TreatEnd) -> String,
    val checking: () -> String,
    val shown: (Pin) -> String = { it.title },
    val notice: TreatNotice = TreatNotice.NONE,
)

@Suppress("TooManyFunctions")
class Treat(
    private val store: TreatStore,
    private val pins: () -> List<Pin>,
    private val ports: TreatPorts,
    private val operations: Operations?,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val chosen = MutableStateFlow(store.read())
    val choice: StateFlow<TreatChoice> = chosen.asStateFlow()

    private val state = MutableStateFlow<TreatStatus>(idleFor(chosen.value))
    val status: StateFlow<TreatStatus> = state.asStateFlow()

    private var job: Job? = null
    private var stopping: Job? = null
    private var owed: TreatRunning? = null

    val diagnostics: Map<String, String>
        get() = mapOf(
            "treat.pin" to (chosen.value.pinKey ?: "none"),
            "treat.tv" to (chosen.value.targetId ?: "none"),
            "treat.minutes" to chosen.value.minutes.toString(),
            "treat.end" to chosen.value.end.name,
            "treat.fade" to chosen.value.fade.toString(),
            "treat.status" to state.value.toString(),
        )

    init {
        Diag.log(TAG, "dewidebug treat loaded: ${chosen.value}; status ${state.value}")
    }

    fun resume() {
        val running = store.readRunning()
        val id = running.targetId?.takeIf { running.on } ?: return
        if (!running.timerSet) return checkLater(running)
        val tv = running.targetLabel ?: id
        val title = running.title.orEmpty()
        val left = running.endsAtMs - clock()
        if (left <= 0) {
            Diag.log(
                TAG,
                "dewidebug treat \"$title\" on $tv ended ${-left / MS_PER_S}s ago while the app was away; clearing it",
            )
            store.writeRunning(TreatRunning())
            return
        }
        state.value = TreatStatus.On(running.named, tv, running.endsAtMs, running.end, fellBack = false)
        Diag.log(
            TAG,
            "dewidebug treat \"$title\" on $tv still has ${left / MS_PER_S}s to run; watching the Pi's timer again",
        )
        job = scope.launch { follow(id, running) }
    }

    private suspend fun follow(id: String, record: TreatRunning) {
        val mine = currentCoroutineContext()[Job]
        val tv = record.targetLabel ?: id
        val title = record.title.orEmpty()
        var ended: Settled.Over? = null
        var finished = false
        try {
            operations.tracking(KEY, OperationKind.TREAT, ports.subject(record.named, tv)) { progress ->
                val settled = if (record.timerSet) {
                    Settled.On(record)
                } else {
                    progress?.detail(ports.checking())
                    looking(id, record)
                }
                when (settled) {
                    is Settled.On -> watchingFound(id, title, tv, settled.running, progress)
                    is Settled.Over -> {
                        currentCoroutineContext().ensureActive()
                        ended = settled
                        if (settled.stopped) {
                            OperationEnd.Cancelled(playing = false)
                        } else {
                            OperationEnd.Failed(settled.why)
                        }
                    }
                    Settled.Replaced -> OperationEnd.Replaced
                }.also { finished = true }
            }
        } finally {
            if (!finished) cancelled(mine, title, tv)
        }
        ended?.let { settledAsOver(record, it.why) } ?: over(title, tv)
    }

    private suspend fun watchingFound(
        id: String,
        title: String,
        tv: String,
        running: TreatRunning,
        progress: Operations.Progress?,
    ): OperationEnd {
        state.value = TreatStatus.On(running.named, tv, running.endsAtMs, running.end, fellBack = false)
        return watching(id, title, tv, running.endsAtMs, running.end, clock(), restored = true) {
            progress?.detail(it)
        }
    }

    fun choose(next: TreatChoice, why: String) {
        val after = next.clamped
        val before = chosen.value
        if (after == before) return
        chosen.value = after
        store.write(after)
        Diag.log(TAG, "dewidebug treat defaults saved from $why: $before -> $after")
        val idle = state.value.let { it is TreatStatus.NotSetUp || it is TreatStatus.Ready || it is TreatStatus.Failed }
        if (idle) state.value = idleFor(after)
    }

    fun restore(restored: TreatChoice) = choose(restored, "a backup restore")

    fun tap(why: String) {
        when (val now = state.value) {
            is TreatStatus.Starting ->
                Diag.log(TAG, "dewidebug treat tap from $why ignored: already starting on ${now.tv}")
            is TreatStatus.On -> stop("tapped from $why")
            TreatStatus.NotSetUp ->
                Diag.log(TAG, "dewidebug treat tap from $why: nothing is chosen yet (${chosen.value})")
            else -> start(why)
        }
    }

    fun start(why: String, override: TreatChoice? = null) {
        val now = (override ?: chosen.value).clamped
        val pin = now.pinKey?.let { key -> pins().firstOrNull { it.key == key } }
        val targetId = now.targetId
        if (pin == null || targetId.isNullOrBlank()) {
            val failure = TreatFailure.PlaylistGone(now.pinKey).takeIf { now.pinKey != null }
            Diag.log(TAG, "dewidebug treat start from $why refused: choice=$now pinFound=${pin != null}")
            state.value = failure?.let(TreatStatus::Failed) ?: TreatStatus.NotSetUp
            return
        }
        if (state.value is TreatStatus.Starting || state.value is TreatStatus.On) {
            return Diag.log(TAG, "dewidebug treat start from $why ignored: ${state.value}")
        }
        val label = ports.targets.value.firstOrNull { it.target.id == targetId }?.target?.label
            ?: now.targetLabel
            ?: targetId
        Diag.log(
            TAG,
            "dewidebug treat start from $why: \"${pin.title}\" on $label for ${now.minutes} min, end=${now.end} " +
                "fade=${now.fade} (${if (override != null) "this time only, defaults kept" else "saved defaults"})",
        )
        val shown = ports.shown(pin)
        state.value = TreatStatus.Starting(shown, label)
        owed = store.readRunning().takeIf { it.on && !it.timerSet } ?: owed
        val before = job ?: stopping
        before?.cancel()
        job = scope.launch {
            before?.join()
            run(Attempt(pin, shown, targetId, label, now), why)
        }
    }

    fun stop(why: String) {
        val before = state.value
        Diag.log(TAG, "dewidebug treat stop ($why): was $before")
        job?.let {
            it.cancel()
            stopping = it
        }
        job = null
        store.writeRunning(TreatRunning())
        ports.notice.off("stopped: $why")
        state.value = idleFor(chosen.value)
        owed?.let { checkLater(it.copy(stopAsked = true)) }
    }

    private suspend fun run(attempt: Attempt, why: String) {
        val mine = currentCoroutineContext()[Job]
        val pin = attempt.pin
        val label = attempt.label
        var outcome: Began? = null
        var failure: TreatFailure? = null
        val subject = ports.subject(attempt.shown, label)
        var finished = false
        try {
            operations.tracking(KEY, OperationKind.TREAT, subject) { progress ->
                progress?.report(starting = true)
                when (val began = begin(attempt)) {
                    is Began.Failed -> {
                        failure = began.failure
                        finished = true
                        OperationEnd.Failed(began.failure.detail)
                    }
                    is Began.Started -> {
                        outcome = began
                        progress?.report(starting = false)
                        watching(
                            attempt.targetId,
                            pin.title,
                            label,
                            began.endsAtMs,
                            began.end,
                            clock(),
                            restored = false,
                        ) { progress?.detail(it) }.also { finished = true }
                    }
                }
            }
        } finally {
            if (!finished) cancelled(mine, pin.title, label, attempt.leftOver)
        }
        val problem = failure
        if (problem != null) {
            Diag.warn(TAG, "dewidebug treat start from $why failed: ${problem.detail}")
            ports.notice.off("failed")
            state.value = TreatStatus.Failed(problem)
            val unsettled = attempt.leftOver ?: owed
            if (unsettled != null) checkLater(unsettled) else store.writeRunning(TreatRunning())
            return
        }
        if (outcome != null) over(pin.title, label)
    }

    private fun cancelled(mine: Job?, title: String, tv: String, leftOver: TreatRunning? = null) {
        if (job === mine) {
            Diag.log(TAG, "dewidebug treat \"$title\" on $tv was stopped from the strip, so it is reset here too")
            job = null
            store.writeRunning(TreatRunning())
            ports.notice.off("stopped from the strip")
            state.value = idleFor(chosen.value)
        }
        val unsettled = leftOver ?: owed?.copy(stopAsked = true) ?: return
        if (job == null) {
            checkLater(unsettled)
        } else if (leftOver != null) {
            Diag.log(TAG, "dewidebug treat \"$title\" on $tv may still be playing; the next start settles it first")
            owed = leftOver
        }
    }

    private fun over(title: String, tv: String) {
        if (state.value !is TreatStatus.On) return
        Diag.log(TAG, "dewidebug treat \"$title\" on $tv is over")
        job = null
        store.writeRunning(TreatRunning())
        ports.notice.off("over")
        state.value = idleFor(chosen.value)
    }

    private sealed interface Began {
        data class Started(val endsAtMs: Long, val end: TreatEnd) : Began
        data class Failed(val failure: TreatFailure) : Began
    }

    private class Attempt(
        val pin: Pin,
        val shown: String,
        val targetId: String,
        val label: String,
        val choice: TreatChoice,
    ) {
        var accepted = false
        var leftOver: TreatRunning? = null
    }

    private suspend fun begin(attempt: Attempt): Began {
        val pin = attempt.pin
        val label = attempt.label
        val live = ports.targets.value
        val target = live.firstOrNull { it.target.id == attempt.targetId }
            ?: return Began.Failed(TreatFailure.TvNotFound(label, live.map { it.target.label }))
        val content = when (val found = ports.content(pin)) {
            is TreatContentResult.Failed -> return Began.Failed(TreatFailure.NothingToPlay(attempt.shown, found.why))
            is TreatContentResult.Found -> found.content
        }
        if (content.items.isEmpty()) {
            return Began.Failed(TreatFailure.NothingToPlay(attempt.shown, "it has nothing in it"))
        }
        val refusal = content.items.firstNotNullOfOrNull { target.plays.refusal(it) }
        if (refusal != null) return Began.Failed(TreatFailure.WontTake(label, refusal))
        val plan = TreatRules.plan(attempt.choice, target.canSwitchOff, ports.fadeSeconds())
        Diag.log(
            TAG,
            "dewidebug treat plan for \"${pin.title}\" on $label: ${content.items.size} item(s), " +
                "end asked=${attempt.choice.end} effective=${plan.end} fellBack=${plan.fellBack} " +
                "canSwitchOff=${target.canSwitchOff} " +
                "ask=${plan.ask}",
        )
        earlierWithNoEnd()?.let { return Began.Failed(it) }
        val record = TreatRunning(
            targetId = attempt.targetId,
            targetLabel = label,
            title = pin.title,
            shownTitle = attempt.shown,
            endsAtMs = clock() + plan.ask.seconds * MS_PER_S,
            end = plan.end,
            timerSet = false,
            ask = plan.ask,
            itemIds = content.items.map { it.item.id.value },
        )
        store.writeRunning(record)
        try {
            return send(attempt, record, plan, content)
        } catch (cancelled: CancellationException) {
            if (!attempt.accepted || !stopQuietly(attempt.targetId, "the start was cancelled")) {
                attempt.leftOver = record.copy(stopAsked = true)
            }
            throw cancelled
        }
    }

    private suspend fun earlierWithNoEnd(): TreatFailure? {
        val earlier = owed ?: return null
        val id = earlier.targetId ?: return null
        val settled = settle(id, earlier)
        Diag.log(
            TAG,
            "dewidebug treat \"${earlier.title}\" on $id was still being looked for when another was started -> " +
                "${settled ?: "no clear answer, so the new one is not sent"}",
        )
        if (settled == null) {
            return TreatFailure.NoClearAnswer(earlier.targetLabel ?: id, "an earlier treat there has no end yet")
        }
        owed = null
        return null
    }

    private suspend fun send(attempt: Attempt, record: TreatRunning, plan: TreatPlan, content: TreatContent): Began {
        val targetId = attempt.targetId
        val label = attempt.label
        val taken = when (val answer = ports.play(targetId, content, plan.ask)) {
            is HomeAnswer.Ok -> answer.value
            is HomeAnswer.No -> takenAfterAll(targetId, record, answer) ?: return notTaken(attempt, record, answer)
        }
        attempt.accepted = true
        val playing = if (taken.starting) ports.awaitStarted(targetId) else taken
        if (playing == null || !playing.playing) {
            return stopped(attempt, record, TreatFailure.WontTake(label, playing?.problem ?: "it did not start"))
        }
        val left = when (val armed = ports.arm(targetId, plan.ask)) {
            is HomeAnswer.Ok -> plan.ask.seconds * MS_PER_S
            is HomeAnswer.No -> {
                val held = TreatRules.timerLeftMs(playing, plan.ask)
                Diag.warn(
                    TAG,
                    "dewidebug treat: the timer could not be set on $label again (${armed.reason}); " +
                        "the one that went with the play has ${(held ?: 0) / MS_PER_S}s left",
                )
                held ?: return stopped(attempt, record, TreatFailure.TimerNotSet(label, armed.reason))
            }
        }
        val endsAt = clock() + left
        store.writeRunning(record.copy(endsAtMs = endsAt, timerSet = true))
        state.value = TreatStatus.On(attempt.shown, label, endsAt, plan.end, plan.fellBack)
        ports.notice.on(attempt.shown, label, endsAt)
        Diag.log(
            TAG,
            "dewidebug treat is on: \"${attempt.pin.title}\" on $label until $endsAt (${left / MS_PER_S}s), the Pi " +
                "holds the timer" +
                if (plan.fellBack) "; $label cannot be switched off, so it stops instead" else "",
        )
        return Began.Started(endsAt, plan.end)
    }

    private fun HomeAnswer.No.leavesDoubt(): Boolean =
        httpCode?.let { it >= SERVER_ERROR } ?: (reason != HomePiCall.NOT_SIGNED_IN)

    private suspend fun takenAfterAll(targetId: String, record: TreatRunning, answer: HomeAnswer.No): TargetState? {
        if (!answer.leavesDoubt()) return null
        repeat(LOOKS) { n ->
            if (n > 0) delay(LOOK_GAP_MS)
            val look = ports.look(targetId)
            val ours = look.state?.takeIf { TreatRules.holds(it, record.itemIds) }
            Diag.log(
                TAG,
                "dewidebug treat: no clear answer to the play on $targetId (${answer.reason}), look ${n + 1} of " +
                    "$LOOKS: answered=${look.answered} playing=${look.state?.playing} " +
                    "starting=${look.state?.starting} ours=${ours != null}",
            )
            if (ours != null) return ours
        }
        return null
    }

    private fun notTaken(attempt: Attempt, record: TreatRunning, answer: HomeAnswer.No): Began.Failed {
        val doubt = answer.leavesDoubt()
        Diag.log(
            TAG,
            "dewidebug treat: ${attempt.label} did not take it (${answer.reason}); nothing stopped, " +
                if (doubt) "and it is looked for again in case it plays after all" else "it was a clear no",
        )
        if (!doubt) return Began.Failed(TreatFailure.WontTake(attempt.label, answer.reason))
        attempt.leftOver = record
        return Began.Failed(TreatFailure.NoClearAnswer(attempt.label, answer.reason))
    }

    private suspend fun stopped(attempt: Attempt, record: TreatRunning, failure: TreatFailure): Began.Failed {
        if (!stopQuietly(attempt.targetId, failure.detail)) attempt.leftOver = record
        return Began.Failed(failure)
    }

    private suspend fun stopQuietly(targetId: String, why: String): Boolean = withContext(NonCancellable) {
        when (val answer = ports.stopNow(targetId)) {
            is HomeAnswer.Ok -> {
                Diag.log(TAG, "dewidebug treat stopped $targetId ($why): it answered playing=${answer.value.playing}")
                true
            }
            is HomeAnswer.No -> {
                Diag.warn(TAG, "dewidebug treat could not stop $targetId ($why): ${answer.reason}")
                false
            }
        }
    }

    private sealed interface Settled {
        data class On(val running: TreatRunning) : Settled
        data class Over(val why: String, val stopped: Boolean = false) : Settled
        data object Replaced : Settled
    }

    private fun checkLater(record: TreatRunning) {
        owed = null
        val id = record.targetId ?: return
        if (clock() >= record.endsAtMs + GIVE_UP_AFTER_MS) {
            return settledAsOver(record, "its time was over more than an hour ago")
        }
        store.writeRunning(record)
        job = scope.launch { follow(id, record) }
    }

    private suspend fun looking(id: String, record: TreatRunning): Settled {
        val mine = currentCoroutineContext()[Job]
        val giveUpAt = record.endsAtMs + GIVE_UP_AFTER_MS
        Diag.log(
            TAG,
            "dewidebug treat \"${record.title}\" on $id may be playing with no end known here; looking every " +
                "${LOOK_AGAIN_MS / MS_PER_S}s until $giveUpAt [stopAsked=${record.stopAsked}]",
        )
        try {
            while (clock() < giveUpAt) {
                val settled = settle(id, record)
                if (settled != null) return settled
                delay(LOOK_AGAIN_MS)
            }
        } catch (cancelled: CancellationException) {
            if (job != null && job !== mine) {
                Diag.log(TAG, "dewidebug treat on $id is no longer looked for: another start took over")
                return Settled.Replaced
            }
            val asked = record.copy(stopAsked = true)
            if (job === mine) store.writeRunning(asked)
            stopOnce(id, asked)
            throw cancelled
        }
        return Settled.Over("the home server never answered")
    }

    private suspend fun stopOnce(id: String, asked: TreatRunning) = withContext(NonCancellable) {
        val settled = settle(id, asked)
        Diag.log(
            TAG,
            "dewidebug treat on $id: the person called the looking off; tried once to stop it -> " +
                "${settled ?: "no clear answer"}; not looking again",
        )
    }

    private fun settledAsOver(record: TreatRunning, why: String) {
        Diag.log(TAG, "dewidebug treat \"${record.title}\" on ${record.targetId} is no longer looked for: $why")
        store.writeRunning(TreatRunning())
        val failure = (state.value as? TreatStatus.Failed)?.failure
        if (failure is TreatFailure.NoClearAnswer) {
            state.value = TreatStatus.Failed(TreatFailure.WontTake(failure.tv, why))
        }
    }

    private suspend fun settle(id: String, record: TreatRunning): Settled? {
        val look = ports.look(id)
        if (!look.answered) return null
        val now = look.state?.takeIf { TreatRules.holds(it, record.itemIds) }
            ?: return neverStarted(id, look.state, record)
        if (record.stopAsked) return stoppedOrUnknown(id, "a stop asked for earlier did not reach it")
        val ask = record.ask ?: return stoppedOrUnknown(id, "its timer request was not kept")
        val held = TreatRules.timerLeftMs(now, ask)
        val leftMs = held ?: (record.endsAtMs - clock()).coerceAtLeast(MS_PER_S)
        Diag.log(TAG, "dewidebug treat found playing on $id: timer held=${held != null}, ${leftMs / MS_PER_S}s left")
        if (held == null) {
            val armed = ports.arm(id, ask.copy(seconds = (leftMs / MS_PER_S).toInt()))
            if (armed is HomeAnswer.No) return stoppedOrUnknown(id, "its timer could not be set: ${armed.reason}")
        }
        val running = record.copy(endsAtMs = clock() + leftMs, timerSet = true)
        store.writeRunning(running)
        ports.notice.on(running.named, running.targetLabel ?: id, running.endsAtMs)
        return Settled.On(running)
    }

    private suspend fun neverStarted(id: String, state: TargetState?, record: TreatRunning): Settled? {
        val over = Settled.Over("it did not start")
        if (state == null || !TreatRules.failedHoldingTimer(state, record)) return over
        val off = ports.arm(id, TargetSleepAsk(SleepKind.OFF))
        Diag.log(TAG, "dewidebug treat never started on $id; its timer there taken off=${off is HomeAnswer.Ok}")
        return over.takeIf { off is HomeAnswer.Ok }
    }

    private suspend fun stoppedOrUnknown(id: String, why: String): Settled? =
        if (stopQuietly(id, why)) Settled.Over("it was stopped, $why", stopped = true) else null

    @Suppress("LongParameterList")
    private suspend fun watching(
        targetId: String,
        title: String,
        tv: String,
        endsAtMs: Long,
        end: TreatEnd,
        startedAtMs: Long,
        restored: Boolean,
        detail: (String) -> Unit = {},
    ): OperationEnd {
        var lastMinutes = -1
        try {
            while (true) {
                val now = clock()
                val left = endsAtMs - now
                if (left <= 0) {
                    Diag.log(TAG, "dewidebug treat \"$title\" on $tv: time is up, the Pi's timer ends it (end=$end)")
                    return OperationEnd.Done(1)
                }
                val minutes = TreatRules.minutesLeft(left)
                if (minutes != lastMinutes) {
                    lastMinutes = minutes
                    detail(ports.detail(minutes, end))
                    Diag.log(TAG, "dewidebug treat \"$title\" on $tv: $minutes min left")
                }
                val target = ports.targets.value.firstOrNull { it.target.id == targetId }
                val timerGone = target != null && target.hasNoTimer()
                if (timerGone && now - startedAtMs > TIMER_GRACE_MS && left > EARLY_MARGIN_MS) {
                    Diag.log(
                        TAG,
                        "dewidebug treat \"$title\" on $tv: the Pi has no timer armed with ${left / MS_PER_S}s " +
                            "still to run (playing=${target?.playing} restored=$restored); the treat ended early",
                    )
                    return OperationEnd.Done(1)
                }
                delay(TICK_MS)
            }
        } catch (cancelled: CancellationException) {
            Diag.log(TAG, "dewidebug treat \"$title\" on $tv: stopped from the strip or the tile; stopping the TV now")
            stopQuietly(targetId, "stopped by the person")
            throw cancelled
        }
    }

    private fun TargetState.hasNoTimer(): Boolean = sleep == null && !starting

    private fun idleFor(choice: TreatChoice): TreatStatus =
        if (choice.complete) TreatStatus.Ready else TreatStatus.NotSetUp

    private companion object {
        const val TAG = "treat"
        const val KEY = "treat"
        const val MS_PER_S = 1_000L
        const val MS_PER_MINUTE = 60_000L
        const val TICK_MS = 5_000L
        const val TIMER_GRACE_MS = 30_000L
        const val EARLY_MARGIN_MS = 15_000L
        const val SERVER_ERROR = 500
        const val LOOKS = 3
        const val LOOK_GAP_MS = 5_000L
        const val LOOK_AGAIN_MS = 30_000L
        const val GIVE_UP_AFTER_MS = 60 * MS_PER_MINUTE
    }
}
