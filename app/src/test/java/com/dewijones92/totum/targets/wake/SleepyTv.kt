package com.dewijones92.totum.targets.wake

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.data.targets.needsTheDeviceOn
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.Ended
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.targets.InMemoryPlayOn
import com.dewijones92.totum.targets.InMemoryTargetColours
import com.dewijones92.totum.targets.TargetsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher

internal const val TV = "tv"

internal fun sleepyItem(id: String) = PlayableItem(
    MediaItem(
        MediaItemId(id),
        SourceId("feed"),
        "Episode $id",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
    ),
    PlayHandle.Podcast(),
)

/** A home server with one TV, which comes on for whatever starts something there, as the real one does. */
internal class SleepyTv(loaded: List<String> = emptyList()) : TargetsApi {
    var tv = TargetState(
        Target(TV, "The TV", TargetKind.TV),
        entries = loaded.map { TargetEntry(sleepyItem(it).toBackup()) },
        at = if (loaded.isEmpty()) -1 else 0,
        power = TargetPower.ASLEEP,
        canSwitchOff = true,
    )

    /** Other devices of the same house. */
    var others = emptyList<TargetState>()

    /** What the home server says instead of doing it. */
    var refusal: HomeAnswer.No? = null

    /** Why it does not say how its devices are, while everything else still works. */
    var unseen: HomeAnswer.No? = null

    /** What a switch off waits for. */
    var switchesOffAfter: CompletableDeferred<Unit>? = null

    /** What was sent, in order. */
    val sent = mutableListOf<String>()
    var reads = 0

    /** What a switch off leaves behind, for a device that does not say whether it is off. */
    var afterSwitchOff: (TargetState) -> TargetState = { it.copy(power = TargetPower.ASLEEP, playing = false) }

    override suspend fun targets(): HomeAnswer<TargetsAnswer> {
        reads++
        unseen?.let { return it }
        return HomeAnswer.Ok(TargetsAnswer(listOf(tv) + others))
    }

    override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> {
        sent += "${request.mode} ${request.items.joinToString { it.itemId }}"
        refusal?.let { return it }
        val added = request.items.map { TargetEntry(it) }
        if (request.needsTheDeviceOn(tv)) {
            comesOn()
            tv = tv.copy(entries = added + tv.entries, at = 0, playing = true)
        } else {
            tv = tv.copy(entries = tv.entries + added)
        }
        return HomeAnswer.Ok(tv)
    }

    override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
        sent += control.action.name
        if (control.needsTheDeviceOn) comesOn()
        if (control.action == TargetAction.SWITCH_OFF) {
            switchesOffAfter?.await()
            tv = afterSwitchOff(tv)
        }
        return HomeAnswer.Ok(tv)
    }

    private fun comesOn() {
        if (tv.power == TargetPower.ASLEEP) tv = tv.copy(power = TargetPower.WAKING)
    }
}

/** A phone with a page of the app in front, so that somebody can be asked. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class PhoneByASleepyTv(
    val pi: SleepyTv = SleepyTv(),
    var atHome: Boolean? = false,
    somebodyLooks: Boolean = true,
) {
    val test = TestScope(UnconfinedTestDispatcher())
    private val clock: () -> Long = { test.testScheduler.currentTime }

    var childHasIt = false
    val told = mutableListOf<String>()

    private val words = object : WakeWords {
        override fun nobodyToAsk(device: String) = "nobody to ask about $device"

        override fun notWithAChild(device: String) = "not with a child: $device"
    }
    val gate = WakeGate({ atHome }, { childHasIt }, words, { told += it }, clock)
    val wayBack = WayBack(nowMs = clock)
    val operations = Operations()
    val ended = mutableListOf<Ended>()
    val playedHere = mutableListOf<String>()

    val targets = TargetsRepository(
        pi,
        { Requester("me", "My phone") },
        InMemoryTargetColours(),
        test.backgroundScope,
        operations,
        playHere = { items, _, _, _ -> playedHere += items.map { it.item.id.value } },
        playOn = InMemoryPlayOn(),
        nowMs = clock,
        wakes = Wakes(gate, wayBack),
        working = UnconfinedTestDispatcher(test.testScheduler),
    )

    val question: WakeQuestion? get() = gate.question.value

    /** What the rows on every tab offer to take back now. */
    val offered: List<String> get() =
        wayBack.woken.value.filter { it.offersTheWayBack(targets.selected.value) }.map { it.id }

    init {
        test.backgroundScope.launch { operations.ended.collect { ended += it } }
        if (somebodyLooks) test.backgroundScope.launch { gate.question.collect {} }
    }

    fun pickTheTv() = targets.choose(targets.options.value.first { it.id == TV })

    fun answer(answer: WakeAnswer) = gate.answer(checkNotNull(question) { "nothing was asked" }, answer)
}
