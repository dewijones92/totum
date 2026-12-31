package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.home.SignedInDevicesApi
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.HomeKey
import com.dewijones92.totum.playback.cast.tv.PairedTvs
import com.dewijones92.totum.playback.cast.tv.TotumTvControl
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvStay
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Whether [device] may play from home with this phone gone. [endsAtMs] is when a visit is over at the latest. */
data class LetTvInQuestion(val device: DiscoveredDevice, val endsAtMs: Long?)

/** The home server as this phone is signed in to it: null while it is not, or while the kid lock is on. */
fun interface HomeForTvs {
    fun address(): String?
}

/** The home server address a TV may be given, or null under the kid lock, signed out, or while home is silent. */
fun homeAddressForTvs(
    kidLocked: Boolean,
    token: String,
    homeAnswers: Boolean,
    homeServerBase: String,
): String? {
    val open = !kidLocked && token.isNotBlank() && homeAnswers
    return homeServerBase.takeIf { open && it.isNotBlank() }?.let { "https://${HomeServerHosts.app(it)}" }
}

/**
 * Lets a Totum TV play its own queue from the home server, with this phone gone (ADR 332). A token is made only after
 * the TV has proved who it is, and is ended again when it could not be handed over. That is owed from before it is
 * made, so that it is ended also when this app is closed in between.
 */
class TvFromHome(
    private val tvs: PairedTvs,
    private val server: SignedInDevicesApi,
    private val home: HomeForTvs,
    private val operations: Operations,
    private val scope: CoroutineScope,
    private val signedOutLater: () -> String,
    private val onLetIn: suspend () -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val asking = MutableStateFlow<LetTvInQuestion?>(null)
    val question: StateFlow<LetTvInQuestion?> = asking.asStateFlow()

    /** One at a time: a sign-out that is still owed must never end the token that is being made. */
    private val oneAtATime = Mutex()

    private val debts = MutableStateFlow(0)

    init {
        tvs.notes.onOwed = { debts.update { it + 1 } }
    }

    /** Only a TV that has heard whose it is: a visit that it does not know of would leave this phone there for good. */
    fun canLetIn(device: DiscoveredDevice): Boolean =
        device.protocol == DiscoveredProtocol.TOTUM_TV && !device.remembered && stayOf(device) != null &&
            home.address() != null

    fun ask(device: DiscoveredDevice, why: String) {
        val can = canLetIn(device)
        Diag.log(TAG, "dewidebug may the TV ${device.deviceId} play from home? [why=$why asked=$can]")
        if (can) asking.value = LetTvInQuestion(device, (stayOf(device) as? TvStay.Visit)?.untilMs)
    }

    fun answer(yes: Boolean) {
        val device = asking.value?.device ?: return
        asking.value = null
        Diag.log(TAG, "dewidebug the TV ${device.deviceId} may play from home: ${if (yes) "yes" else "not now"}")
        if (yes) letIn(device)
    }

    private fun letIn(device: DiscoveredDevice) {
        scope.launch {
            operations.track("let-tv-in", OperationKind.LET_TV_IN, device.name) {
                val why = oneAtATime.withLock { handOver(device) }
                Diag.log(TAG, "dewidebug letting the TV ${device.deviceId} in ended [${why ?: "it is in"}]")
                if (why == null) onLetIn()
                why?.let { OperationEnd.Failed(it) } ?: OperationEnd.Done(1)
            }
        }
    }

    /** Null when the TV has its key, or else why not. */
    private suspend fun handOver(device: DiscoveredDevice): String? {
        val id = device.deviceId.orEmpty()
        val secret = tvs.secretFor(id)
        val address = home.address()
        if (secret == null || address == null) return HomePiCall.NOT_SIGNED_IN
        val calls = TvCalls(device.host, device.port, id)
        val asked = when (val proved = withContext(ioDispatcher) { calls.askForHome(tvs.phoneId, secret) }) {
            is TvAnswer.Yes -> proved.value
            else -> return proved.whyNot(isHeard = true)
        }
        val before = tvs.notes.standingOf(id)
        tvs.notes.owe(id)
        var mayBeIn = true
        var isToldLater = false
        var why: String? = null
        try {
            when (val made = server.letATvIn(id, device.name, visit = stayOf(device) != TvStay.Mine)) {
                is HomeAnswer.No -> {
                    why = made.reason
                    mayBeIn = !made.isARefusal
                    if (!mayBeIn) tvs.notes.stands(id, before)
                }
                is HomeAnswer.Ok -> {
                    why = give(calls, asked, HomeKey.of(address, made.value.token))
                    if (why == null) tvs.notes.wasLetIn(id)
                    mayBeIn = why != null
                }
            }
        } finally {
            if (mayBeIn) isToldLater = !withContext(NonCancellable) { signOut(id) }
        }
        return if (isToldLater) "$why\n${signedOutLater()}" else why
    }

    /** Any other failure can come after the token was made. */
    private val HomeAnswer.No.isARefusal: Boolean
        get() = !unreachable && (piTooOld || httpCode in REFUSED)

    private suspend fun give(calls: TvCalls, asked: TvCalls.HomeAsked, key: HomeKey?): String? {
        if (key == null) return HomePiCall.MADE_NO_SENSE
        return withContext(ioDispatcher) { calls.giveHome(asked, key) }.whyNot(isHeard = false)
    }

    private fun stayOf(device: DiscoveredDevice): TvStay? = tvs.stayOf(device.deviceId.orEmpty())

    private fun TvAnswer<*>.whyNot(isHeard: Boolean): String? = when (this) {
        is TvAnswer.Yes -> null
        is TvAnswer.No -> "❌ " + TotumTvControl.wordsFor(this).replaceFirstChar(Char::uppercase)
        is TvAnswer.Silent -> "❌ " + TotumTvControl.wordsFor(this, isHeard).replaceFirstChar(Char::uppercase)
    }

    /** True when the home server knows it. Otherwise it is noted, and told at the next contact. */
    private suspend fun signOut(id: String): Boolean {
        val isDone = server.signOut(id) is HomeAnswer.Ok
        if (isDone) tvs.notes.wasSignedOut(id) else tvs.notes.owe(id)
        return isDone
    }

    /** For a TV that was to be signed out while the home server did not answer. */
    fun signOutLater(id: String): String {
        tvs.notes.owe(id)
        return signedOutLater()
    }

    /**
     * Tells the home server what it is owed for as long as it [answers]: at once, also what comes to be owed meanwhile,
     * and what it refused again after a pause that grows.
     */
    suspend fun tellWhatIsOwed(answers: Flow<Boolean>) {
        combine(answers, debts) { isAnswering, _ -> isAnswering }.collectLatest { isAnswering ->
            var pauseMs = FIRST_PAUSE_MS
            while (isAnswering && !isAllTold()) {
                delay(pauseMs)
                pauseMs = (pauseMs * 2).coerceAtMost(LONGEST_PAUSE_MS)
            }
        }
    }

    private suspend fun isAllTold(): Boolean = oneAtATime.withLock {
        tvs.notes.owed().forEach { id ->
            Diag.log(TAG, "dewidebug a sign-out that was owed for the TV $id: told=${signOut(id)}")
        }
        tvs.notes.owed().isEmpty()
    }

    private companion object {
        const val TAG = "tv-receiver"
        val REFUSED = 400..499
        const val FIRST_PAUSE_MS = 30_000L
        const val LONGEST_PAUSE_MS = 3_600_000L
    }
}
