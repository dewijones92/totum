package com.dewijones92.totum.ui.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.DeviceMark
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.KnownDevice
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.homeserver.MyDevices
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.settings.AppPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** Who is signed in to the home server, what is known about them, and what ending those sign-ins came to (ADR 341). */
class MyDevicesViewModel(
    private val mine: MyDevices,
    private val preferences: AppPreferences,
    private val operations: Operations,
    private val words: Words,
) : ViewModel() {

    /** What the progress strip says. A device's name is not in it: the strip's words are logged. */
    class Words(val looking: String, val ending: String)

    sealed interface UiState {
        data object Asking : UiState

        data class Listed(
            val here: SignedInDevice?,
            val others: List<SignedInDevice>,
            /** Asked to go, and the server has not answered yet. */
            val ending: Set<String> = emptySet(),
            /** Why a device is still here, by its id. */
            val stayed: Map<String, String> = emptyMap(),
            /** The server did not give the list when it was asked again, so this is the one from before. */
            val trouble: NoList? = null,
        ) : UiState

        data class NoList(val why: Why, val reason: String? = null) : UiState
    }

    /** What is known besides the sign-ins themselves. The page is of use without it. */
    data class About(
        val known: Map<String, KnownDevice> = emptyMap(),
        val facts: Facts = Facts.ASKING,
        /** Signed in since the page was looked at the time before. */
        val newOnes: Set<String> = emptySet(),
        /** What was written about them on this device. */
        val marks: Map<String, DeviceMark> = emptyMap(),
    )

    enum class Facts { ASKING, HERE, PI_TOO_OLD, NOT_NOW }

    enum class Why {
        NO_SERVER_SET_UP,
        NOT_SIGNED_IN,

        /** The server does not know the token: it was ended there, unused for a month, or is the old shared one. */
        SIGNED_OUT_THERE,
        NO_ANSWER,
        SERVER_TOO_OLD,

        /** Cancel was touched in the progress strip. */
        STOPPED,
        SOMETHING_ELSE,
    }

    private val shown = MutableStateFlow<UiState>(UiState.Asking)
    val state: StateFlow<UiState> = shown.asStateFlow()

    private val told = MutableStateFlow(About())
    val about: StateFlow<About> = told.asStateFlow()

    private var looking: Job? = null

    /** Whose list is on the page. With another token it would be somebody else's. */
    private var listedFor: String? = null

    init {
        viewModelScope.launch {
            mine.labels.labels.collect { labels ->
                told.update { it.copy(marks = labels.devices.associate { one -> one.signIn to one.mark }) }
            }
        }
    }

    /** Asks the server again. What is on the page stays until the answer is there. */
    fun refresh() {
        // Forgotten first: one that ends for a newer one has nothing to say about the page.
        looking.also { looking = null }?.cancel()
        val settings = preferences.settings.value
        val missing = when {
            settings.homeServerBase.isBlank() -> Why.NO_SERVER_SET_UP
            settings.homeServerToken.isBlank() -> Why.NOT_SIGNED_IN
            else -> null
        }
        if (missing != null) {
            Diag.log(TAG, "dewidebug my devices: nothing to ask, $missing")
            shown.value = UiState.NoList(missing)
            return
        }
        if (shown.value is UiState.NoList) shown.value = UiState.Asking
        looking = viewModelScope.launch {
            val thisLook = coroutineContext.job
            // Beside the job that Cancel ends: what the server is told is seen through, and the page does not wait.
            val asking = viewModelScope.async { look(settings.homeServerToken) }
            try {
                val end = operations.track("my-devices", OperationKind.TASK, words.looking) { asking.await() }
                if (end is OperationEnd.Failed) nothingMoreComes(Why.SOMETHING_ELSE, end.why)
            } catch (cancelled: CancellationException) {
                asking.cancel()
                if (looking === thisLook) nothingMoreComes(Why.STOPPED)
                throw cancelled
            }
        }
    }

    private suspend fun look(askedWith: String): OperationEnd = when (val answer = mine.signedIn.list()) {
        is HomeAnswer.Ok -> OperationEnd.Done(answer.value.size).also {
            listedFor = askedWith
            list(answer.value)
            lookUp(answer.value)
        }
        is HomeAnswer.No -> OperationEnd.Failed(answer.reason).also { noList(answer, askedWith) }
    }

    /** Whatever still says that it is asking, says from now on that it is not, so that there is a way to ask again. */
    private fun nothingMoreComes(why: Why, reason: String? = null) {
        val (list, facts) = (shown.value == UiState.Asking) to (told.value.facts == Facts.ASKING)
        if (!list && !facts) return
        Diag.log(TAG, "dewidebug my devices: the look is over with questions open [list=$list facts=$facts]")
        shown.update { now -> if (now == UiState.Asking) UiState.NoList(why, reason) else now }
        told.update { now -> if (now.facts == Facts.ASKING) now.copy(facts = Facts.NOT_NOW) else now }
    }

    private suspend fun lookUp(found: List<SignedInDevice>) {
        found.firstOrNull { it.isThisOne }?.let { here ->
            val now = KnownDevice(here.id, facts = mine.teller.facts(), toldAtMs = System.currentTimeMillis())
            told.update { it.copy(known = it.known + (here.id to now)) }
        }
        mine.teller.tell("my devices is open", now = true)
        when (val answer = mine.book.about(found.map { it.id })) {
            is HomeAnswer.Ok -> {
                mine.words.add(answer.value.map { it.facts.playsOn })
                told.update { now ->
                    now.copy(known = now.known + answer.value.associateBy { it.signIn }, facts = Facts.HERE)
                }
            }
            is HomeAnswer.No -> {
                val why = if (answer.piTooOld) Facts.PI_TOO_OLD else Facts.NOT_NOW
                Diag.log(TAG, "dewidebug my devices: nothing known about them, $why")
                told.update { it.copy(facts = why) }
            }
        }
    }

    /** Keeps what somebody wrote about a device. It stays on this one. */
    fun mark(device: SignedInDevice, mark: DeviceMark) = mine.labels.change { it.put(device, mark) }

    /**
     * Ends the sign-ins of [ids], one after the other, and says why the first that stayed did, or null when all are
     * gone. It runs in the scope of whoever calls it, so that it need not stop half-way when the page is left.
     */
    suspend fun signOut(ids: List<String>): String? {
        val busy = (shown.value as? UiState.Listed)?.ending.orEmpty()
        val asked = ids.filterNot { it in busy }
        if (asked.isEmpty()) return null
        change { it.copy(ending = it.ending + asked, stayed = it.stayed - asked.toSet()) }
        var why: String? = null
        try {
            operations.track("sign-out-devices", OperationKind.TASK, words.ending) { progress ->
                why = signOutEach(asked) { done -> progress.report(step = done, steps = asked.size) }
                why?.let { OperationEnd.Failed(it) } ?: OperationEnd.Done(asked.size)
            }
        } finally {
            change { it.copy(ending = it.ending - asked.toSet()) }
            refresh()
        }
        return why
    }

    private suspend fun signOutEach(ids: List<String>, atStep: (Int) -> Unit): String? {
        var firstReason: String? = null
        var noUseGoingOn: HomeAnswer.No? = null
        ids.forEachIndexed { index, id ->
            atStep(index + 1)
            when (val answer = noUseGoingOn ?: mine.signedIn.signOut(id)) {
                is HomeAnswer.Ok -> {
                    change { it.copy(others = it.others.filterNot { device -> device.id == id }) }
                    mine.book.forget(id)
                    told.update { it.copy(known = it.known - id) }
                }
                is HomeAnswer.No -> {
                    val reason = laterFor(id).takeIf { answer.unreachable } ?: answer.reason
                    if (answer.unreachable || answer.httpCode == HTTP_UNAUTHORIZED) noUseGoingOn = answer
                    firstReason = firstReason ?: reason
                    change { it.copy(ending = it.ending - id, stayed = it.stayed + (id to reason)) }
                }
            }
        }
        Diag.log(TAG, "dewidebug asked for ${ids.size} sign-out(s): ${firstReason ?: "all gone"}")
        return firstReason
    }

    private fun laterFor(id: String): String? {
        val isTv = (shown.value as? UiState.Listed)?.others.orEmpty().any { it.id == id && it.isTv }
        return if (isTv) mine.signOutTvLater(id) else null
    }

    private fun list(found: List<SignedInDevice>) {
        mine.words.add(found.map { it.name })
        noteNewOnes(found)
        mine.labels.change { it.following(found) }
        shown.update { before -> listedAfter(before, found) }
    }

    /** The page was left, so what it marked as new has been seen. */
    fun left() = told.update { it.copy(newOnes = emptySet()) }

    /** What is new stays marked for as long as the page is open, however often the list is read again. */
    private fun noteNewOnes(found: List<SignedInDevice>) {
        val ids = found.map { it.id }.toSet()
        val others = found.filterNot { it.isThisOne }.map { it.id }.toSet()
        val fresh = mine.seen.ids?.let { others - it }.orEmpty()
        mine.seen.ids = ids
        told.update { it.copy(newOnes = (it.newOnes + fresh).intersect(others)) }
        Diag.log(TAG, "dewidebug my devices: ${ids.size} signed in, ${fresh.size} of them new since the last look")
    }

    private fun listedAfter(before: UiState, found: List<SignedInDevice>): UiState {
        val (here, others) = found.partition { it.isThisOne }
        val listed = before as? UiState.Listed
        val ids = others.map { it.id }.toSet()
        return UiState.Listed(
            here.firstOrNull(),
            others,
            listed?.ending.orEmpty().intersect(ids),
            listed?.stayed.orEmpty().filterKeys { it in ids },
        )
    }

    /** A list that is on the page stays there when the server cannot be heard, with why a device stayed on it. */
    private fun noList(answer: HomeAnswer.No, askedWith: String) {
        val why = when {
            answer.unreachable -> Why.NO_ANSWER
            answer.httpCode == HTTP_UNAUTHORIZED -> Why.SIGNED_OUT_THERE
            answer.httpCode == HTTP_NOT_FOUND || answer.piTooOld -> Why.SERVER_TOO_OLD
            else -> Why.SOMETHING_ELSE
        }
        Diag.warn(TAG, "dewidebug my devices: no list, $why (${answer.reason})")
        val none = UiState.NoList(why, answer.reason)
        val keeps = listedFor == askedWith && (why == Why.NO_ANSWER || why == Why.SOMETHING_ELSE)
        shown.update { now -> if (keeps && now is UiState.Listed) now.copy(trouble = none) else none }
    }

    private fun change(how: (UiState.Listed) -> UiState.Listed) =
        shown.update { now -> if (now is UiState.Listed) how(now) else now }

    companion object {
        private const val TAG = "devices"
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_NOT_FOUND = 404

        fun factory(container: AppContainer, words: Words): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MyDevicesViewModel(container.myDevices, container.appPreferences, container.operations, words)
            }
        }
    }
}
