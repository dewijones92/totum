package com.dewijones92.totum.targets

import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.LogOnChange
import com.dewijones92.totum.data.backup.titleOf
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.history.KnownItems
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.data.history.recordedAs
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.home.WholeQueues
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.targets.HandedResolve
import com.dewijones92.totum.data.targets.InMemoryPlayCursor
import com.dewijones92.totum.data.targets.PiPlayCollector
import com.dewijones92.totum.data.targets.PlayCursorStore
import com.dewijones92.totum.data.targets.PlayOn
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.SwitchOffTick
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPlays
import com.dewijones92.totum.data.targets.TargetPlaysAnswer
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetSleepAsk
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.begunOf
import com.dewijones92.totum.data.targets.needsTheDeviceOn
import com.dewijones92.totum.data.targets.playingOnTheScreenOf
import com.dewijones92.totum.data.targets.toWire
import com.dewijones92.totum.data.targets.wouldWake
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.canonicalItemId
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking
import com.dewijones92.totum.playback.SleepFade
import com.dewijones92.totum.playback.cast.HomeLan
import com.dewijones92.totum.queue.QueueDestination
import com.dewijones92.totum.queue.SentTo
import com.dewijones92.totum.targets.wake.A_TAP_COUNTS_FOR_MS
import com.dewijones92.totum.targets.wake.LEFT_ASLEEP
import com.dewijones92.totum.targets.wake.OffFromTheNotice
import com.dewijones92.totum.targets.wake.OffQuestion
import com.dewijones92.totum.targets.wake.OnFor
import com.dewijones92.totum.targets.wake.WakeReason
import com.dewijones92.totum.targets.wake.WakeVerdict
import com.dewijones92.totum.targets.wake.Wakes
import com.dewijones92.totum.targets.wake.leftAsleep
import com.dewijones92.totum.targets.wake.wakeReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration

enum class Polled { READ, FAILED, FRESH_ENOUGH }

@Suppress("TooManyFunctions", "LargeClass")
class TargetsRepository(
    client: TargetsApi?,
    private val requester: suspend () -> Requester,
    private val colourStore: TargetColourStore,
    private val scope: CoroutineScope,
    private val operations: Operations? = null,
    private val playHere: (List<PlayableItem>, QueueMode, QueueGroup?, MediaItemId?) -> Unit = { _, _, _, _ -> },
    private val words: TargetWords? = null,
    private val sleepFade: () -> Duration = { SleepFade.DEFAULT_LENGTH },
    private val playOn: PlayOnStore = InMemoryPlayOn(),
    private val unmetered: () -> Boolean = { true },
    private val resumePointMs: suspend (MediaItemId) -> Long? = { null },
    private val handOver: (PlayableItem) -> HandedResolve? = { null },
    private val phoneFiles: PhoneFileSharing = PhoneFileSharing.NONE,
    private val nowMs: () -> Long = { System.nanoTime() / NANOS_PER_MILLI },
    playLog: suspend (PlayableItem, PlayedOn, Long?) -> Unit = { _, _, _ -> },
    playCursor: PlayCursorStore = InMemoryPlayCursor(),
    known: KnownItems = KnownItems.NONE,
    private val skipCategories: () -> Set<SkipCategory>? = { null },
    val places: PlacesFromDevices? = null,
    private val placesToSend: PlacesToSend? = null,
    private val phonePicked: () -> Unit = {},
    private val karaoke: KaraokeOnDevices = KaraokeOnDevices(),
    val wakes: Wakes = Wakes(),
    working: CoroutineDispatcher = Dispatchers.Default,
    /** How long the phone has been on, asleep or not. */
    elapsed: () -> Long = { System.nanoTime() / NANOS_PER_MILLI },
) : QueueDestination, TargetDeck {

    private val pi: TargetsApi? = client?.let { WholeQueues(it, working) }

    val available: Boolean get() = pi != null

    private val recordPlay: suspend (PlayableItem, PlayedOn, Long?) -> Unit = { item, on, atMs ->
        playLog(known.recordedAs(item, on), on, atMs)
    }

    private val collector = pi?.let { api ->
        PiPlayCollector({ after -> playsAndPlaces(api, after) }, playCursor, recordPlay, nowMs)
    }

    private val recorder = TargetPlayRecorder(
        scope,
        { item, on -> recordPlay(item, on, null) }
    ) { collector?.piHoldsLog != true }

    private suspend fun playsAndPlaces(api: TargetsApi, after: Long?): HomeAnswer<TargetPlaysAnswer> {
        val book = places ?: return api.plays(after)
        val answer = api.playsAndPlaces(after, book.ask(requester().id))
        if (answer is HomeAnswer.Ok) book.arrived(answer.value.places)
        return answer
    }

    suspend fun collectPlays(why: String) {
        collector?.collect(why)
    }

    private val live = MutableStateFlow<List<TargetState>>(emptyList())
    private val shown = MutableStateFlow<List<TargetState>>(emptyList())
    val targets: StateFlow<List<TargetState>> = shown.asStateFlow()

    val queues = DeviceQueueEdits(scope, { shown.value }, ::control, ::settleEdit, ::show, nowMs) { !isOwn(it) }

    private val chosen = MutableStateFlow(playOn.load())
    private val homeNow = MutableStateFlow(false)

    val atHome: StateFlow<Boolean> = homeNow.asStateFlow()

    private val failing = MutableStateFlow(false)
    private val listedAny = MutableStateFlow(false)

    val homeUnreachable: StateFlow<Boolean> = combine(failing, listedAny, chosen) { down, listed, last ->
        down && (listed || last != null)
    }.stateIn(scope, SharingStarted.Eagerly, false)

    private val address = MutableStateFlow<String?>(null)

    val browserAddress: StateFlow<String?> = combine(address, homeNow) { found, atHome ->
        found.takeIf { atHome }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    val options: StateFlow<List<PlayOnOption>> = combine(live, homeNow) { states, atHome ->
        PlayOn.options(states, atHome)
    }.stateIn(scope, SharingStarted.Eagerly, PlayOn.options(emptyList(), false))

    val selected: StateFlow<String?> = combine(chosen, options) { last, offered ->
        PlayOn.destination(last, offered)
    }.stateIn(scope, SharingStarted.Eagerly, null)

    val playingOn: StateFlow<Map<String, Target>> = combine(live, homeNow) { states, atHome ->
        PlayOn.playingNow(states.filter { atHome || it.target.kind.reachableAway })
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val chosenColours = MutableStateFlow(colourStore.load())
    private val painted = MutableStateFlow(TargetColours.resolve(emptyList(), chosenColours.value))
    val colours: StateFlow<Map<String, Long>> = painted.asStateFlow()

    val colourChoices: StateFlow<Map<String, Long>> = chosenColours.asStateFlow()

    private val waking = ConcurrentHashMap.newKeySet<String>()

    private val trouble = MutableStateFlow<String?>(null)
    private var troubleFromRead = false
    private var failures = 0
    private val changes = LogOnChange("targets")
    private val answers = TargetAnswerLog()
    val problem: StateFlow<String?> = trouble.asStateFlow()

    private val picks = MutableStateFlow(0L)

    /** Counts every pick of a home device and every play it takes, also when it was the chosen one already. */
    val devicePicks: StateFlow<Long> = picks.asStateFlow()

    private val forAWhile = ChosenForAWhile(scope, elapsed) { select(null) }

    /** Somebody else holds it, so this phone neither keeps it chosen nor plays in its place, and logs nothing of it. */
    private fun isOwn(id: String?): Boolean = id != null && targetOf(id)?.kind == TargetKind.OWN_DEVICE

    /** An own device looks a song up by itself: it is told the name, sealed, and no page. */
    private fun karaokeFor(id: String): KaraokeOnDevices? = karaoke.takeUnless { isOwn(id) }

    /** Its queue or its player is on the screen. */
    fun lookedAt(id: String) {
        if (chosen.value == id && isOwn(id)) forAWhile.used()
    }

    fun select(id: String?, wake: Boolean = false) {
        if (id != null) picks.update { it + 1 }
        val power = id?.let(::powerOf)
        val offered = id?.let(::optionOf)
        choose(id, "power=$power wake=$wake byHand=${offered?.switchedOnByHand}")
        if (id != null && wake && offered?.wakesWhenPicked == true) {
            Diag.log("targets", "${targetOf(id)?.label ?: id} was picked while asleep; to be woken if that is wanted")
            command(id, TargetAction.WAKE)
        } else if (wake && power == TargetPower.ASLEEP) {
            Diag.log("targets", "${targetOf(id)?.label ?: id} was picked while off; it comes on by hand, so no wake")
        }
    }

    private class Pick(val id: String, val was: String?, val atMs: Long)

    @Volatile private var lastPick: Pick? = null

    /** The pick that a question about waking [id] belongs to, if there is one. */
    private fun pickBehind(id: String): Pick? =
        lastPick?.takeIf { it.id == id && nowMs() - it.atMs < A_PICK_ASKS_WITHIN_MS }.also { lastPick = null }

    private fun choose(id: String?, how: String) {
        if (isOwn(id)) forAWhile.used() else forAWhile.over()
        if (chosen.value == id) return
        lastPick = id?.let { Pick(it, was = chosen.value, nowMs()) }
        val was = chosen.value ?: "this phone"
        Diag.log(
            "targets",
            "play on ${id ?: "this phone"} (was $was), $how",
        )
        chosen.value = id
        playOn.save(id.takeUnless(::isOwn))
        if (!troubleFromRead) trouble.value = null
    }

    val lastUsed: String? get() = chosen.value.takeUnless(::isOwn)

    fun restoreLastUsed(id: String?) {
        Diag.log(
            "targets",
            "last Play on… device restored from a backup: ${id ?: "this phone"} (was ${chosen.value ?: "this phone"})",
        )
        chosen.value = id
        playOn.save(id)
    }

    fun choose(option: PlayOnOption) = if (option.isPhone) choosePhone() else select(option.target.id, wake = true)

    /** For a tap that also plays: the play wakes the device, and asks first where that is asked. */
    fun chooseToPlay(option: PlayOnOption) = if (option.isPhone) choosePhone() else select(option.target.id)

    fun choosePhone() {
        phonePicked()
        select(null)
    }

    private fun destinationNow(): String? {
        forAWhile.check()
        return PlayOn.destination(chosen.value, PlayOn.options(live.value, homeNow.value))
    }

    fun troubleLine(state: TargetState): String? {
        val trouble = state.trouble
        val shaped = words
        if (trouble == null || shaped == null) return state.problem
        val title = trouble.itemId?.let { id -> state.entries.firstOrNull { it.item.itemId == id } }
            ?.let { ItemShields.titleOf(it.item) }
        return shaped.trouble(state.target.label, trouble, title, state.target.kind)
    }

    private fun describe(answer: HomeAnswer.No): String =
        if (answer.httpCode == UNAUTHORIZED) words?.signInAgain() ?: SIGN_IN_AGAIN else answer.reason

    fun targetOf(id: String): Target? = live.value.firstOrNull { it.target.id == id }?.target

    fun recolour(id: String, colour: Long) {
        val was = painted.value[id]
        chosenColours.value += (id to colour)
        colourStore.save(chosenColours.value)
        Diag.log(
            "targets",
            "dewidebug $id recoloured by choice to ${colour.toString(HEX)} (was ${was?.toString(HEX)}, " +
                "its name would give ${nameColourOf(id)}); choices now ${chosenColours.value.size}",
        )
        paint(live.value.map { it.target })
    }

    fun resetColour(id: String) {
        if (id !in chosenColours.value) {
            Diag.log("targets", "dewidebug $id colour reset asked but it has no chosen colour, nothing to clear")
            return
        }
        chosenColours.value -= id
        colourStore.save(chosenColours.value)
        Diag.log(
            "targets",
            "dewidebug $id colour reset to the one its name gives (${nameColourOf(id)}); " +
                "choices now ${chosenColours.value.size}",
        )
        paint(live.value.map { it.target })
    }

    fun restoreColourChoices(saved: Map<String, Long>) {
        val added = saved.filterKeys { it !in chosenColours.value }
        Diag.log(
            "targets",
            "dewidebug colour choices restored from a backup: ${saved.size} in the backup, ${added.size} added, " +
                "${saved.size - added.size} already chosen on this phone and kept",
        )
        if (added.isEmpty()) return
        chosenColours.value += added
        colourStore.save(chosenColours.value)
        paint(live.value.map { it.target })
    }

    private fun nameColourOf(id: String): String? =
        live.value.firstOrNull { it.target.id == id }?.let { TargetColours.forName(it.target.label).toString(HEX) }

    private var lastReadAtMs: Long? = null
    private val order = RequestOrder()

    suspend fun refreshIfOlderThan(maxAgeMs: Long, why: String): Polled {
        val age = lastReadAtMs?.let { nowMs() - it }
        if (age != null && age < maxAgeMs) return Polled.FRESH_ENOUGH
        return if (refresh(why)) Polled.READ else Polled.FAILED
    }

    suspend fun refresh(why: String): Boolean {
        val home = pi ?: return false
        val seq = order.issue()
        val answer = home.targets(live.value)
        if (!order.admitsRead(seq, why, ok = answer is HomeAnswer.Ok)) return answer is HomeAnswer.Ok
        return when (answer) {
            is HomeAnswer.No -> {
                trouble.value = describe(answer)
                troubleFromRead = true
                failures++
                noteOutage()
                if (failures >= HOME_LOST_AFTER && homeNow.value) {
                    Diag.log("targets", "home server not answering for $failures reads in a row; no longer at home")
                    homeNow.value = false
                }
                if (failures == 1 || failures % FAILURE_LOG_EVERY == 0) {
                    Diag.log("targets", "targets not read ($why), $failures in a row: ${answer.reason}")
                }
                false
            }
            is HomeAnswer.Ok -> {
                lastReadAtMs = nowMs()
                if (failures > 0) Diag.log("targets", "targets read again after $failures failed read(s)")
                failures = 0
                noteOutage()
                if (troubleFromRead) trouble.value = null
                val read = order.newestOnly(answer.value.targets, live.value, seq, why)
                live.value = read
                wakes.wayBack.seen(read)
                queues.piUnderstands(answer.value.queueEdits)
                karaoke.piSays(answer.value.karaoke)
                show()
                collector?.collect(why)
                recorder.noteWholeRead(read.filterNot { it.target.kind == TargetKind.OWN_DEVICE }, why)
                read.forEach(answers::note)
                listedAny.value = read.isNotEmpty()
                noteAddress(answer.value.browserAddress)
                markHome(why)
                showWakes(read)
                paint(read.map { it.target })
                val summary = read.joinToString { "${it.target.label}[${it.entries.size}]" }
                changes.log(READ_KEY, summary, "read ($why): $summary")
                true
            }
        }
    }

    private fun noteOutage() {
        val down = failures >= HOME_LOST_AFTER
        if (down == failing.value) return
        failing.value = down
        Diag.log(
            "targets",
            if (down) {
                "home devices unreachable: $failures reads in a row failed, so the picker offers only this phone " +
                    "and says why (devices known=${live.value.size} remembered=${chosen.value ?: "none"})"
            } else {
                "home devices reachable again"
            },
        )
    }

    suspend fun watchWhile(everyMs: Long = WATCH_MS) {
        while (true) {
            refresh("watching")
            delay(everyMs)
        }
    }

    private sealed interface MayStart {
        /** [state] is of the device that comes on for it. Null when nothing sleeps. */
        class Yes(val state: TargetState? = null, val fromAway: Boolean = false) : MayStart

        class No(val answer: HomeAnswer.No) : MayStart
    }

    /** Everything that could wake a sleeping device passes here (ADR 359). */
    private suspend fun mayStart(
        id: String,
        needsItOn: (TargetState) -> Boolean,
        reason: (TargetState) -> WakeReason,
    ): MayStart {
        if (lastReadAtMs != null) refreshIfOlderThan(POWER_KNOWN_FOR_MS, "before something starts on $id")
        val state = heldOf(id)?.takeIf(needsItOn)
        val sleeper = state?.wouldWake ?: return MayStart.Yes()
        val pick = pickBehind(id)
        val verdict = wakes.gate.mayWake(id, sleeper, reason(state))
        if (verdict is WakeVerdict.Wake) return MayStart.Yes(state, verdict.fromAway)
        if (verdict == WakeVerdict.OnlyOpen && chosen.value != id) select(id)
        if (verdict == WakeVerdict.Cancelled && pick != null && chosen.value == id) {
            Diag.log("targets", "$id: picking it was cancelled, back to ${pick.was ?: "this phone"}")
            choose(pick.was, "the question was cancelled")
        }
        return MayStart.No(HomeAnswer.No("😴 $sleeper was left asleep", LEFT_ASLEEP))
    }

    /** What cannot be sent from here is refused before anybody is asked to wake something for it. */
    private suspend fun mayStart(id: String, asked: TargetQueueRequest, setUpBefore: Boolean): MayStart {
        val refusal = phoneFiles.refusal(targetOf(id)?.label ?: id, asked, karaokeFor(id))
        return when {
            refusal != null -> MayStart.No(HomeAnswer.No(refusal, PHONE_FILES_REFUSED))
            setUpBefore -> MayStart.Yes()
            else -> mayStart(id, asked::needsTheDeviceOn) { asked.wakeReason() }
        }
    }

    /** Whether [request] is not to be sent, because the device sleeps and is not to be woken for it. */
    suspend fun leavesAsleep(id: String, request: TargetQueueRequest): Boolean =
        (mayStart(id, request, setUpBefore = false) as? MayStart.No)?.answer?.leftAsleep == true

    /** Puts the way back down as the send goes out, and takes it away again when that was refused. */
    private suspend fun waking(
        id: String,
        start: MayStart.Yes,
        send: suspend () -> HomeAnswer<TargetState>,
    ): HomeAnswer<TargetState> {
        val isNew = start.state?.let { wakes.wayBack.sent(it, start.fromAway) } == true
        val answer = send()
        if (isNew && answer is HomeAnswer.No && answer.neverReachedTheDevice()) wakes.wayBack.refused(id)
        return answer
    }

    /** With no code, or one of the server's own faults, the device may have been woken all the same. */
    private fun HomeAnswer.No.neverReachedTheDevice(): Boolean =
        httpCode?.let { it < SERVER_ERROR && it != CONFLICT } == true

    /** [setUpBefore] is for what somebody arranged to happen by itself, such as a treat: that asks nothing. */
    suspend fun queue(
        id: String,
        asked: TargetQueueRequest,
        setUpBefore: Boolean = false,
    ): HomeAnswer<TargetState> {
        val home = pi ?: return HomeAnswer.No("❌ No home server set")
        val start = when (val may = mayStart(id, asked, setUpBefore)) {
            is MayStart.No -> return may.answer
            is MayStart.Yes -> may
        }
        val request = when (val prepared = phoneFiles.prepared(targetOf(id)?.label ?: id, asked, karaokeFor(id))) {
            is Prepared.Send -> prepared.request
            is Prepared.Refuse -> return HomeAnswer.No(prepared.reason, PHONE_FILES_REFUSED)
        }
        noteSending(id, request)
        lookedAt(id)
        val asTheyStood = places?.takeUnless { isOwn(id) }
            ?.asTheyStand(request.items.map { it.itemId }, request::begunOf)
        val seq = order.issue()
        val told = request.copy(understandsStarting = true, skipCategories = skipCategories()?.toWire())
        val answer = waking(id, start) { home.queue(id, told, heldOf(id)) }
        logAnswer(id, "${request.mode} of ${request.items.size}", answer)
        val refused = answer is HomeAnswer.No && answer.httpCode?.let { it < SERVER_ERROR } == true
        if (!refused) asTheyStood?.let { places?.sent(it, answered = answer is HomeAnswer.Ok) }
        if (answer is HomeAnswer.Ok) taken(id, answer.value, seq)
        return answer
    }

    private fun taken(id: String, state: TargetState, seq: Long) {
        replace(state, seq)
        markHome("$id answered")
        if (!troubleFromRead) trouble.value = null
    }

    private fun noteSending(id: String, request: TargetQueueRequest) {
        Diag.log(
            "targets",
            "sending to $id: ${request.mode} of ${request.items.size} " +
                "[${request.items.joinToString(limit = LOGGED_IDS) { it.itemId }}] startItem=${request.startItemId} " +
                "startAtMs=${request.startAtMs ?: "none, the Pi resumes as usual"} " +
                "shuffle=${request.shuffle} loop=${request.loop} repeat=${request.repeat} " +
                "places=${request.places?.size ?: "none said"} " +
                "startOver=${request.places.orEmpty().filterValues { it == 0L }.keys}",
        )
    }

    suspend fun pausedForADevice(id: String, positionMs: Long, durationMs: Long?) {
        if (isOwn(id)) return
        val paused = NotedPlace.whereItPaused(positionMs, durationMs) ?: return
        places?.paused(id, paused)
    }

    suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
        val home = pi ?: return HomeAnswer.No("❌ No home server set")
        val may = if (control.needsTheDeviceOn) mayStart(id, { true }) { control.wakeReason(it) } else MayStart.Yes()
        val start = when (may) {
            is MayStart.No -> return may.answer
            is MayStart.Yes -> may
        }
        Diag.log(
            "targets",
            "sending to $id: ${control.action} index=${control.index} itemId=${control.itemId} " +
                "itemIds=${control.itemIds?.size} positionMs=${control.positionMs} volume=${control.volume} " +
                "repeat=${control.repeat} sound=${control.sound} edit=${control.edit?.summary} " +
                "playingId=${control.playingId} revision=${control.revision}",
        )
        lookedAt(id)
        val seq = order.issue()
        val held = heldOf(id)
        val answer = waking(id, start) { home.control(id, karaokeFor(id)?.asTold(control, held) ?: control, held) }
        logAnswer(id, control.action.name, answer)
        if (answer is HomeAnswer.Ok) taken(id, answer.value, seq)
        return answer
    }

    private fun logAnswer(id: String, what: String, answer: HomeAnswer<TargetState>) {
        when (answer) {
            is HomeAnswer.Ok -> Diag.log(
                "targets",
                "$id answered $what: playing=${answer.value.playing} starting=${answer.value.starting} " +
                    "at=${answer.value.at} of ${answer.value.entries.size} trouble=${answer.value.trouble?.kind}",
            )
            is HomeAnswer.No -> Diag.warn(
                "targets",
                "$id answered $what with no: HTTP ${answer.httpCode} ${answer.reason}"
            )
        }
    }

    override fun act(id: String, control: TargetControl) {
        scope.launch {
            val answer = control(id, control)
            if (answer is HomeAnswer.No && !answer.leftAsleep) refused(id, control.action.name, answer)
        }
    }

    private suspend fun refused(id: String, what: String, answer: HomeAnswer.No) {
        trouble.value = describe(answer)
        troubleFromRead = false
        Diag.warn("targets", "$id $what failed: ${answer.reason}")
        if (answer.httpCode == CONFLICT) refresh("the queue changed under $what")
    }

    private suspend fun settleEdit(id: String, edit: QueueEdit, answer: HomeAnswer<TargetState>) {
        when (answer) {
            is HomeAnswer.No -> if (!answer.leftAsleep) refused(id, edit.summary, answer)
            is HomeAnswer.Ok -> if (heldOf(id)?.entries != answer.value.entries) {
                refresh("a read passed the answer to ${edit.summary}")
            }
        }
    }

    private fun heldOf(id: String): TargetState? = live.value.firstOrNull { it.target.id == id }

    @Synchronized
    private fun show() {
        shown.value = queues.over(karaoke.named(live.value))
    }

    suspend fun requesterNow(): Requester = requester()

    suspend fun placesOf(items: List<PlayableItem>, starting: StartingAt?): Map<String, Long>? =
        placesToSend?.of(items, starting)

    private fun markHome(why: String) {
        val metered = !unmetered()
        val now = PlayOn.atHome(homeServerAnswered = true, onUnmeteredNetwork = !metered)
        if (now != homeNow.value) {
            Diag.log("targets", "at home is now $now ($why): home server answered, metered connection=$metered")
            homeNow.value = now
        }
    }

    override fun elsewhere(): String? = destinationNow()?.let { targetOf(it)?.label ?: it }

    override fun take(items: List<PlayableItem>, mode: QueueMode, group: QueueGroup?, startAt: MediaItemId?): Boolean {
        val id = destinationNow()
        if (id == null) {
            if (items.isNotEmpty()) {
                val offered = PlayOn.options(live.value, homeNow.value)
                Diag.log("targets", "play on this phone: ${PlayOn.why(chosen.value, offered, homeNow.value)}")
            }
            return false
        }
        val label = targetOf(id)?.label ?: id
        val plays = live.value.firstOrNull { it.target.id == id }?.plays ?: TargetPlays.ANYTHING
        val refused = items.firstNotNullOfOrNull { item -> plays.refusal(item)?.let { item to it } }
        if (refused != null) {
            Diag.log(
                "targets",
                "not redirecting ${items.size} item(s) to $label: ${refused.first.item.id.value} is refused " +
                    "(${refused.second}), so they play on this phone",
            )
            return false
        }
        if (items.isEmpty()) return true
        if (mode == QueueMode.PLAY) picks.update { it + 1 }
        Diag.log("targets", "redirecting $mode of ${items.size} to $label (the one being looked at)")
        val sent = items.mapTo(HashSet()) { it.item.id.value }
        val heldBefore = live.value.firstOrNull { it.target.id == id }?.entries.orEmpty()
            .mapNotNullTo(HashSet()) { entry -> entry.item.itemId.takeIf { it in sent } }
        if (heldBefore.isNotEmpty()) {
            Diag.log(
                "targets",
                "dewidebug $label already held ${heldBefore.size} of the ${items.size} item(s) sent to it " +
                    "($heldBefore); they are never taken off it again if this send has to be undone",
            )
        }
        scope.launch {
            val play = Redirected(id, label, items, mode, group, startAt, heldBefore, offsAsked[id] ?: 0)
            if (leavesAsleep(id, play.asRequest())) return@launch
            val run: suspend (Operations.Progress?) -> OperationEnd = { redirect(play, it) }
            operations?.track("target:$id", OperationKind.SEND_TO_TARGET, label) { run(it) } ?: run(null)
        }
        return true
    }

    private fun startingItem(play: Redirected): PlayableItem? {
        if (play.mode != QueueMode.PLAY && play.mode != QueueMode.REPLACE) return null
        val id = play.startAt ?: play.items.firstOrNull()?.item?.id ?: return null
        return play.items.firstOrNull { it.item.id == id }
    }

    private fun handedOver(play: Redirected): List<HandedResolve> {
        val item = startingItem(play) ?: return emptyList()
        if (!unmetered()) {
            Diag.log(
                "handover",
                "dewidebug ${item.item.id.value}: on a metered connection the phone's stream address " +
                    "may not suit the Pi, so none is handed over",
            )
            return emptyList()
        }
        return listOfNotNull(handOver(item))
    }

    private suspend fun startPointOf(play: Redirected): Long? {
        val starting = startingItem(play)?.item?.id ?: return null
        val place = resumePointMs(starting)?.takeIf { it > 0 }
        Diag.log(
            "targets",
            "${play.label}: ${starting.value} starts from " +
                (
                    place?.let { "${it}ms, the place this phone would have resumed at" }
                        ?: "no place this phone knows, so the Pi resumes it as usual"
                    ),
        )
        return place
    }

    internal suspend fun redirect(play: Redirected, progress: Operations.Progress? = null): OperationEnd {
        val startAtMs = startPointOf(play)
        val from = startAtMs?.let { at -> startingItem(play)?.let { places?.originOf(it.item.id.value, at) } }
        val request = TargetQueueRequest(
            items = play.items.map { it.toBackup() },
            mode = play.mode,
            groupId = play.group?.id,
            groupTitle = play.group?.title,
            from = requester(),
            startAtMs = startAtMs,
            startItemId = play.startAt?.value,
            handed = handedOver(play),
            places = placesOf(play.items, startingItem(play)?.let { StartingAt(it.item.id, startAtMs) }),
        )
        if (isOwn(play.id)) return play.endOnOwnDevice(queue(play.id, request))
        val end = when (val answer = queue(play.id, request)) {
            is HomeAnswer.No -> answeredNo(play, answer, progress)
            is HomeAnswer.Ok -> settle(play, answer.value, progress)
        }
        if (end is OperationEnd.Done) places?.starts?.sent(from, startAtMs ?: 0, SentTo(play.id, play.label))
        return end
    }

    private suspend fun answeredNo(
        play: Redirected,
        answer: HomeAnswer.No,
        progress: Operations.Progress?,
    ): OperationEnd {
        val code = answer.httpCode
        if (answer.leftAsleep) return OperationEnd.Cancelled(playing = false)
        if (code == PHONE_FILES_REFUSED) {
            return fallBack(
                play,
                answer.reason,
                removeFromPi = false,
                said = answer.reason
            )
        }
        if (code != null && code < SERVER_ERROR) return fallBack(play, describe(answer), removeFromPi = false)
        Diag.warn(
            "targets",
            "${play.label} gave no clear answer to ${play.mode} of ${play.items.size} (${answer.reason}); " +
                "reading it before playing here, in case it took them",
        )
        val seq = order.issue()
        val read = pi?.targets(live.value)
        val seen = (read as? HomeAnswer.Ok)?.value?.targets?.firstOrNull { it.target.id == play.id }
        val asked = play.items.mapTo(HashSet()) { it.item.id.value }
        val addedByThisSend = asked - play.heldBefore
        val holds = seen?.entries?.any { it.item.itemId in addedByThisSend } == true
        val starts = play.mode == QueueMode.PLAY || play.mode == QueueMode.REPLACE
        val currentId = seen?.entries?.getOrNull(seen.at)?.item?.itemId
        val taken = seen?.takeIf { if (starts) currentId in asked && it.isWorkingOnIt() else holds }
        val rule = if (starts) {
            "its current item is one that was asked for and it is working on it"
        } else {
            "an item this send added is queued"
        }
        Diag.log(
            "targets",
            "dewidebug ${play.label} read-back of a lost answer to ${play.mode} [asked=${asked.size} " +
                "heldBefore=${play.heldBefore.size} addedByThisSend=${addedByThisSend.size} " +
                "read=${if (read is HomeAnswer.Ok) "answered" else "no answer"} seen=${seen != null} " +
                "current=$currentId starting=${seen?.starting} playing=${seen?.playing}]: " +
                "${if (taken != null) "taken" else "not taken"}, the rule is that $rule",
        )
        if (taken != null) {
            Diag.log(
                "targets",
                "${play.label} had taken them after all (starting=${taken.starting} playing=${taken.playing})"
            )
            replace(taken, seq)
            return settle(play, taken, progress)
        }
        return fallBack(play, describe(answer), removeFromPi = read !is HomeAnswer.Ok || holds)
    }

    private suspend fun settle(play: Redirected, accepted: TargetState, progress: Operations.Progress?): OperationEnd {
        var state = accepted
        if (state.starting) {
            progress?.report(starting = true)
            state = awaitStart(play.id, play.label) ?: return fallBack(play, STOPPED_ANSWERING, removeFromPi = true)
            progress?.report(starting = false)
        }
        val asked = play.items.mapTo(HashSet()) { it.item.id.value }
        val askedHeld = state.entries.count { it.item.itemId in asked }
        val starts = play.mode == QueueMode.PLAY || play.mode == QueueMode.REPLACE
        val line = troubleLine(state)
        Diag.log(
            "targets",
            "${play.label} answered ${play.mode} of ${play.items.size}: " +
                "askedHeld=$askedHeld (of the items just sent, how many it holds) " +
                "entries=${state.entries.size} stillToCome=${state.stillToCome().size} " +
                "playing=${state.playing} problem=$line",
        )
        return when {
            askedHeld == 0 -> fallBack(play, "it queued none of them", removeFromPi = false)
            starts && !state.playing -> fallBack(play, line ?: "it did not start", removeFromPi = true)
            else -> OperationEnd.Done(askedHeld, note = line)
        }
    }

    suspend fun awaitStart(id: String, label: String): TargetState? {
        var waited = 0L
        var misses = 0
        while (waited < START_WATCH_CAP_MS) {
            delay(START_POLL_MS)
            waited += START_POLL_MS
            if (refresh("watching $label start")) {
                misses = 0
                val state = live.value.firstOrNull { it.target.id == id }
                if (state != null && !state.starting) {
                    Diag.log("targets", "$label finished starting after ${waited}ms: playing=${state.playing}")
                    return state
                }
            } else if (++misses >= START_WATCH_MISSES) {
                Diag.warn("targets", "$label: $misses reads in a row failed while it was starting; giving up")
                return null
            }
        }
        Diag.warn("targets", "$label was still starting after ${waited}ms; giving up on it")
        return live.value.firstOrNull { it.target.id == id }
    }

    suspend fun playOnly(
        id: String,
        items: List<PlayableItem>,
        group: QueueGroup?,
        why: String,
        sleep: TargetSleepAsk? = null,
        setUpBefore: Boolean = false,
    ): HomeAnswer<TargetState> {
        Diag.log(
            "targets",
            "$id: ${items.size} item(s) sent to play and nothing else, with no fall back to the phone ($why)" +
                sleep?.let { ", and a ${it.kind} timer of ${it.seconds}s goes with it" }.orEmpty(),
        )
        val request = TargetQueueRequest(
            items = items.map { it.toBackup() },
            mode = QueueMode.REPLACE,
            groupId = group?.id,
            groupTitle = group?.title,
            from = requester(),
            startItemId = items.firstOrNull()?.item?.id?.value,
            sleep = sleep,
            places = emptyMap(),
        )
        return queue(id, request, setUpBefore)
    }

    suspend fun endPlayback(id: String): HomeAnswer<TargetState> {
        val stopped = control(id, TargetControl(TargetAction.STOP))
        when (stopped) {
            is HomeAnswer.No ->
                Diag.warn("targets", "$id could not be stopped (${stopped.reason}); a timer it holds is left to end it")
            is HomeAnswer.Ok -> if (stopped.value.sleep != null) {
                val cancelled = control(id, TargetControl(TargetAction.SLEEP, sleep = TargetSleepAsk(SleepKind.OFF)))
                Diag.log("targets", "$id stopped but still held a timer; cancelled=${cancelled is HomeAnswer.Ok}")
            }
        }
        return stopped
    }

    private suspend fun fallBack(
        play: Redirected,
        why: String,
        removeFromPi: Boolean,
        said: String? = null,
    ): OperationEnd {
        if ((offsAsked[play.id] ?: 0) != play.offsBefore) {
            Diag.log("targets", "${play.label}: switched off as it was starting ($why), so nothing plays here either")
            return OperationEnd.Cancelled(playing = false)
        }
        Diag.warn(
            "targets",
            "${play.label} did not take ${play.mode} of ${play.items.size} ($why); " +
                "playing them on this phone instead (taking them off ${play.label}: $removeFromPi)",
        )
        playHere(play.items, play.mode, play.group, play.startAt)
        if (removeFromPi) removeSent(play)
        val plain = why.dropWhile { !it.isLetterOrDigit() }
        return OperationEnd.Failed(
            said?.let { "$it. Playing on ${DeviceWord.thisDevice} instead." }
                ?: "⚠️ ${play.label} didn't take it ($plain). Playing on ${DeviceWord.thisDevice} instead.",
        )
    }

    private suspend fun removeSent(play: Redirected) {
        val ids = play.items.map { it.item.id.value }.filterNot { it in play.heldBefore }
        if (ids.isEmpty()) {
            Diag.log(
                "targets",
                "dewidebug ${play.label}: nothing to take off it, every sent item was already on it before",
            )
            return
        }
        val answer = control(play.id, TargetControl(TargetAction.REMOVE, itemIds = ids, stopIfCurrent = true))
        if (answer is HomeAnswer.No) {
            Diag.warn(
                "targets",
                "${play.label}: could not take the ${ids.size} sent item(s) off it again: ${answer.reason}"
            )
        }
    }

    fun command(id: String, action: TargetAction) = act(id, TargetControl(action))

    /** From the device's own page or row. Only what plays on its screen from another device is asked about. */
    fun switchOff(id: String) =
        askOrSwitchOff(id, live.value.playingOnTheScreenOf(id).firstOrNull { it.target.id != id })

    /** From a list of devices, where somebody may not know that another person is watching. */
    fun switchOffFromAList(id: String) = askOrSwitchOff(id, live.value.playingOnTheScreenOf(id).firstOrNull())

    private fun askOrSwitchOff(id: String, inUse: TargetState?) {
        val playing = inUse?.current ?: return switchOffUnasked(id)
        offAsked.value = OffQuestion(id, targetOf(id)?.label ?: id, ItemShields.titleOf(playing.item))
    }

    /** The one way every button switches a device off. What came of it is told. */
    private fun switchOffUnasked(id: String) {
        val label = targetOf(id)?.label ?: id
        scope.launch {
            operations.tracking("off:$id", OperationKind.SWITCH_OFF_TARGET, label) {
                switchOffNow(id)?.let(OperationEnd::NothingBecause) ?: OperationEnd.Done(1)
            }
        }
    }

    private val offAsked = MutableStateFlow<OffQuestion?>(null)
    val offQuestion: StateFlow<OffQuestion?> = offAsked.asStateFlow()

    fun answerOff(question: OffQuestion, yes: Boolean) {
        offAsked.compareAndSet(question, null)
        Diag.log("targets", "${question.id}: switch it off while it plays: $yes")
        if (yes) switchOffUnasked(question.id)
    }

    /** Null when that cannot be asked now. */
    suspend fun whatItIsOnFor(id: String): OnFor? {
        if (!refresh("$id was woken from away")) return null
        val state = heldOf(id)
        val screen = state?.shownOn?.let(::heldOf) ?: state
        return when {
            state == null || state.power == TargetPower.ASLEEP || screen?.power == TargetPower.ASLEEP -> OnFor.NOT_ON
            live.value.playingOnTheScreenOf(id).isNotEmpty() || state.starting -> OnFor.SOMETHING
            state.wouldWake != null -> OnFor.NOT_ON
            else -> OnFor.NOTHING
        }
    }

    /** The tap may have waited for a network, and somebody may use the device by now. */
    suspend fun switchOffFromItsNotice(id: String, tappedMsAgo: Long): OffFromTheNotice {
        val onFor = whatItIsOnFor(id)
        Diag.log("targets", "$id: switch off tapped on its notice ${tappedMsAgo}ms ago; on for ${onFor ?: "not known"}")
        return when {
            onFor == OnFor.NOT_ON -> OffFromTheNotice.Off
            onFor == OnFor.SOMETHING -> OffFromTheNotice.InUse
            tappedMsAgo > A_TAP_COUNTS_FOR_MS -> OffFromTheNotice.AskAgain
            else -> switchOffNow(id)?.let(OffFromTheNotice::NotOff) ?: OffFromTheNotice.Off
        }
    }

    private val offsAsked = ConcurrentHashMap<String, Int>()

    /** Null when it is off, and else the line that says what is known. */
    private suspend fun switchOffNow(id: String): String? {
        offsAsked.merge(id, 1, Int::plus)
        wakes.gate.forget(id)
        wakes.wayBack.goingOff(id, asked = true)
        var isOff = false
        try {
            return askedToSwitchOff(id).also { isOff = it == null }
        } finally {
            if (isOff) wakes.wayBack.switchedOff(id) else wakes.wayBack.goingOff(id, asked = false)
        }
    }

    private suspend fun askedToSwitchOff(id: String): String? {
        val why = when (val answer = control(id, TargetControl(TargetAction.SWITCH_OFF))) {
            is HomeAnswer.No -> {
                refused(id, TargetAction.SWITCH_OFF.name, answer)
                describe(answer)
            }
            is HomeAnswer.Ok -> answer.value.takeIf { it.power != TargetPower.ASLEEP }?.let(::troubleLine)
        }
        Diag.log("targets", "$id: switch off asked from this phone: ${why ?: "it is off"}")
        return why
    }

    fun resetToStart(itemId: MediaItemId) {
        val wanted = canonicalItemId(itemId.value)
        live.value.filterNot { it.target.kind == TargetKind.OWN_DEVICE }.forEach { state ->
            val currentId = state.current?.item?.itemId
            val waiting = state.startsAt.filterKeys { canonicalItemId(it) == wanted && it != currentId }
            if (waiting.isNotEmpty()) {
                Diag.log("targets", "dewidebug ${state.target.id}: marked unplayed, so no longer to start at $waiting")
                act(state.target.id, TargetControl(TargetAction.SEEK, itemIds = waiting.keys.toList()))
            }
            if (currentId != null && canonicalItemId(currentId) == wanted) {
                Diag.log(
                    "targets",
                    "dewidebug ${state.target.id}: $currentId marked unplayed, so it goes back to 0ms " +
                        "[was=${state.positionMs}ms playing=${state.playing}]",
                )
                act(state.target.id, TargetControl(TargetAction.SEEK, positionMs = 0L, itemId = currentId))
            }
        }
    }

    override fun startSleep(id: String, duration: Duration, switchOff: Boolean) = sleep(
        id,
        TargetSleepAsk(SleepKind.AFTER_TIME, duration.inWholeSeconds.toInt(), fadeSeconds(), switchOff = switchOff),
    )

    override fun sleepAfterItems(id: String, itemIds: List<String>, title: String?, switchOff: Boolean) = sleep(
        id,
        TargetSleepAsk(
            SleepKind.AFTER_ITEMS,
            fadeSeconds = fadeSeconds(),
            itemIds = itemIds,
            title = title,
            switchOff = switchOff,
        ),
    )

    override fun cancelSleep(id: String) = sleep(id, TargetSleepAsk(SleepKind.OFF))

    override fun changeSleepSwitchOff(id: String, update: SwitchOffTick.UpdateTimer) = sleep(id, update.ask)

    override fun switchOffNotChanged(id: String, refusal: SwitchOffTick.CannotNameItems) {
        val label = targetOf(id)?.label ?: id
        val line = words?.switchOffNotChanged(label) ?: switchOffNotChangedPlainly
        Diag.warn(
            "targets",
            "$id: the switch off was not changed on the Pi and not saved on this phone: ${refusal.why}; " +
                "the user is told \"$line\"",
        )
        trouble.value = line
        troubleFromRead = false
    }

    fun fadeSeconds(): Int = sleepFade().inWholeSeconds.toInt()

    private fun sleep(id: String, ask: TargetSleepAsk) {
        Diag.log(
            "targets",
            "$id: sleep timer ${ask.kind} seconds=${ask.seconds} fade=${ask.fadeSeconds}s items=${ask.itemIds.size} " +
                "switchOff=${ask.switchOff} onlySwitchOff=${ask.onlySwitchOff} chosen on the phone, sent to the Pi",
        )
        act(id, TargetControl(TargetAction.SLEEP, sleep = ask))
    }

    fun playNextOn(id: String, entry: TargetEntry) {
        scope.launch {
            val request = TargetQueueRequest(
                items = listOf(entry.item),
                mode = QueueMode.NEXT,
                groupId = entry.groupId,
                groupTitle = entry.groupTitle,
                from = requester(),
            )
            Diag.log("targets", "$id: moving ${entry.item.itemId} to play next")
            val answer = queue(id, request)
            if (answer is HomeAnswer.No && !answer.leftAsleep) {
                trouble.value = describe(answer)
                troubleFromRead = false
                Diag.warn("targets", "$id: play next of ${entry.item.itemId} failed: ${answer.reason}")
            }
        }
    }

    private fun showWakes(states: List<TargetState>) {
        val shown = operations ?: return
        states.filter { it.power == TargetPower.WAKING && waking.add(it.target.id) }.forEach { state ->
            val id = state.target.id
            val kind = if (state.startsApp) OperationKind.START_TARGET_APP else OperationKind.WAKE_TARGET
            Diag.log("targets", "${state.target.label} is coming on ($kind); showing it on the progress strip")
            scope.launch {
                try {
                    shown.track("wake:$id", kind, state.target.label) { awaitWake(id) }
                } catch (stopped: CancellationException) {
                    val ours = stopped.message == Operations.CANCELLED_FROM_STRIP && wakes.wayBack.comingOn(id)
                    if (ours && state.canSwitchOff) switchOff(id)
                    throw stopped
                } finally {
                    waking.remove(id)
                }
            }
        }
    }

    private suspend fun awaitWake(id: String): OperationEnd {
        var waited = 0L
        while (powerOf(id) == TargetPower.WAKING && waited < WAKE_WATCH_CAP_MS) {
            delay(WAKE_POLL_MS)
            waited += WAKE_POLL_MS
        }
        val state = live.value.firstOrNull { it.target.id == id }
        Diag.log("targets", "$id: wake watched for ${waited}ms, power now ${state?.power}, problem=${state?.problem}")
        return when (state?.power) {
            TargetPower.ON -> OperationEnd.Done(1)
            TargetPower.ASLEEP -> OperationEnd.Failed(
                state.problem?.dropWhile { !it.isLetterOrDigit() } ?: "it did not wake"
            )
            else -> OperationEnd.Failed("the home server stopped saying whether it woke")
        }
    }

    private fun noteAddress(found: String?) {
        found?.let(HomeLan::remember)
        if (found == address.value) return
        Diag.log(
            "targets",
            "the address to open in a browser to add it is now ${found ?: "none"} (was ${address.value ?: "none"})",
        )
        address.value = found
    }

    private fun powerOf(id: String): TargetPower? = live.value.firstOrNull { it.target.id == id }?.power

    private fun optionOf(id: String): PlayOnOption? =
        PlayOn.options(live.value, homeNow.value).firstOrNull { it.id == id }

    private fun replace(state: TargetState, seq: Long) {
        if (!order.admitsAnswer(state, seq)) return
        lastReadAtMs = nowMs()
        listedAny.value = true
        live.update { all ->
            if (all.any { it.target.id == state.target.id }) {
                all.map { if (it.target.id == state.target.id) state else it }
            } else {
                all + state
            }
        }
        show()
        wakes.wayBack.seen(listOf(state))
        if (state.target.kind != TargetKind.OWN_DEVICE) recorder.noteOne(state)
        answers.note(state)
        collector?.let { found -> scope.launch { found.collect("an answer for ${state.target.label}") } }
        paint(live.value.map { it.target })
    }

    private fun paint(known: List<Target>) {
        val next = TargetColours.resolve(known, chosenColours.value)
        if (next == painted.value) return
        painted.value = next
        val byId = known.associateBy { it.id }
        val summary = next.entries.joinToString {
            val label = byId[it.key]?.label ?: "this phone"
            val origin = if (it.key in chosenColours.value) "chosen" else "from the name \"$label\""
            "${it.key}=${it.value.toString(HEX)} ($origin)"
        }
        Diag.log("targets", "dewidebug colours now $summary")
        val fromNames = known.filter { it.id !in chosenColours.value }
        if (fromNames.isNotEmpty()) {
            FirstUses.note(
                FirstUses.Feature.DEVICE_COLOUR_FROM_NAME,
                "${known.size} device(s) listed, ${fromNames.size} painted from their names",
                summary,
            )
        }
        TargetColours.clashes(known, next).forEach { ids ->
            Diag.log(
                "targets",
                "dewidebug colour clash: ${ids.joinToString { "$it (${byId[it]?.label})" }} " +
                    "are all ${next.getValue(ids.first()).toString(HEX)}; " +
                    "a name gives the same colour on every phone, so pick another on one of them if they must differ",
            )
        }
    }

    private companion object {
        const val WATCH_MS = 2_000L
        const val WAKE_POLL_MS = 500L
        const val WAKE_WATCH_CAP_MS = 45_000L
        const val FAILURE_LOG_EVERY = 30
        const val HOME_LOST_AFTER = 2
        const val READ_KEY = "read"
        const val CONFLICT = 409
        const val UNAUTHORIZED = 401
        const val PHONE_FILES_REFUSED = 412
        const val SERVER_ERROR = 500
        const val START_POLL_MS = 500L
        const val START_WATCH_CAP_MS = 120_000L
        const val START_WATCH_MISSES = 3
        const val LOGGED_IDS = 6
        const val A_PICK_ASKS_WITHIN_MS = 10_000L
        const val POWER_KNOWN_FOR_MS = 10_000L
        const val SIGN_IN_AGAIN = "🔑 Sign in to the home server again"
        val switchOffNotChangedPlainly: String
            get() = "⚠️ The switch off wasn't changed: ${DeviceWord.thisDevice} can't name the items the timer " +
                "counts yet. The timer stands as it was"
        const val STOPPED_ANSWERING = "the home server stopped answering while it started"
        const val HEX = 16
        const val NANOS_PER_MILLI = 1_000_000L
    }
}

private fun TargetState.isWorkingOnIt(): Boolean = starting || playing

internal data class Redirected(
    val id: String,
    val label: String,
    val items: List<PlayableItem>,
    val mode: QueueMode,
    val group: QueueGroup?,
    val startAt: MediaItemId?,
    val heldBefore: Set<String> = emptySet(),
    /** How often the device had been switched off from this phone before this. */
    val offsBefore: Int = 0,
) {
    /** As much of it as tells whether it can be sent and wakes the device, and with what. */
    fun asRequest(): TargetQueueRequest = TargetQueueRequest(
        items = items.map { it.toBackup() },
        mode = mode,
        startItemId = startAt?.value,
    )
}
