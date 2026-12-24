package com.dewijones92.totum.update

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.update.ApkVerdict
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.Checked
import com.dewijones92.totum.data.update.HeldUpdate
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.UpdateFiles
import com.dewijones92.totum.data.update.UpdateStatus
import com.dewijones92.totum.data.update.chooseUpdate
import com.dewijones92.totum.data.update.latestKnown
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal class UpdateFetcher(
    private val check: AppUpdateCheck,
    private val files: UpdateFiles,
    strategy: DownloadStrategy,
    operations: Operations,
    private val news: UpdateNews,
    private val scope: CoroutineScope,
    private val waitAtMost: Duration = ANSWER_WITHIN,
    private val disk: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutableState = MutableStateFlow<UpdateInstall>(UpdateInstall.Idle)
    val state: StateFlow<UpdateInstall> = mutableState.asStateFlow()

    private val delivery = UpdateDelivery(files, strategy, operations, news, mutableState, disk)

    @Volatile private var job: Job? = null

    @Volatile private var lastTap = "none since the app started"

    private val busy: Boolean get() = job?.isActive == true

    init {
        scope.launch { check.status.collect { noticed(it) } }
    }

    fun start() {
        if (busy) {
            Diag.log(TAG, "download asked for while one is already running (${state.value.summary}); not started twice")
            return
        }
        job = scope.launch { fetchTheNewest() }
    }

    fun cancel() {
        Diag.log(TAG, "download cancelled from the banner (state=${state.value.summary})")
        job?.cancel()
    }

    fun releaseToInstall(): Release? = when (val now = state.value) {
        is UpdateInstall.Checking, is UpdateInstall.Downloading -> null
        else -> now.inHand
    }

    fun allowAskedFor(release: Release) {
        mutableState.value = UpdateInstall.Ready(release, allowAsked = true)
    }

    fun fetchAgainBecauseGone(release: Release) {
        Diag.warn(TAG, "install: v${release.version} is gone from the cache; downloading again")
        mutableState.value = UpdateInstall.Idle
        start()
    }

    fun diagnostics(): Map<String, String> =
        mapOf("update.install" to state.value.summary, "update.lastTap" to lastTap)

    private suspend fun noticed(status: UpdateStatus) {
        when (status) {
            is UpdateStatus.UpToDate -> if (!busy) clear()
            is UpdateStatus.OutOfDate -> {
                newerNote(state.value, status.latest)?.let { Diag.log(TAG, it) }
                offerWhatIsHere(status)
            }
            else -> Unit
        }
    }

    private suspend fun offerWhatIsHere(status: UpdateStatus.OutOfDate) {
        if (busy || state.value != UpdateInstall.Idle) return
        val whole = withContext(disk) {
            files.held()
                .filter { it.whole && it.release.version > status.installed }
                .filter { it.release.version <= status.latest.version }
                .sortedByDescending { it.release.version }
                .firstOrNull { files.verdictOn(it.release) == ApkVerdict.Genuine }
        } ?: return
        if (!busy && mutableState.compareAndSet(UpdateInstall.Idle, UpdateInstall.Ready(whole.release))) {
            Diag.log(TAG, "dewidebug v${whole.release.version} was downloaded before, still checks out: offered again")
        }
    }

    private suspend fun clear() {
        mutableState.value = UpdateInstall.Idle
        withContext(disk) { files.keepOnly(emptyList()) }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun fetchTheNewest() {
        val inHand = state.value.inHand
        try {
            mutableState.value = UpdateInstall.Checking(inHand)
            decideAndFetch(inHand)
        } catch (cancelled: CancellationException) {
            backToRest(inHand, "stopped; any part-file stays for next time")
            throw cancelled
        } catch (e: Exception) {
            Diag.warn(TAG, "dewidebug the update stopped on an error", e)
            backToRest(inHand, "stopped by $e")
        }
    }

    private fun backToRest(inHand: Release?, why: String) {
        val now = state.value
        if (now !is UpdateInstall.Checking && now !is UpdateInstall.Downloading) return
        Diag.log(TAG, "download: ${now.summary} $why")
        mutableState.value = inHand?.let { UpdateInstall.Ready(it) } ?: UpdateInstall.Idle
        news.stopped()
    }

    private suspend fun decideAndFetch(inHand: Release?) {
        val known = check.status.value.latestKnown
        val askedAt = clock()
        val problem = askGitHub()
        val answer = "known before the tap: v${known ?: "?"}; after ${clock() - askedAt}ms " +
            (problem?.let { "no answer ($it)" } ?: "GitHub's answer: v${check.status.value.latestKnown ?: "?"}")
        val status = check.status.value
        if (status !is UpdateStatus.OutOfDate) {
            note("$answer; nothing to fetch, status=$status")
            if (status is UpdateStatus.UpToDate) clear() else backToRest(inHand, "has nothing to fetch")
            return
        }
        val held = withContext(disk) { files.held() }
        val choose = { parts: List<HeldUpdate> ->
            chooseUpdate(status.installed, status.latest, problem == null, parts, inHand?.version)
        }
        val choice = choose(held)
        note(
            "$answer; on disk: ${held.ifEmpty { listOf("nothing") }.joinToString()}; " +
                "in hand: ${inHand?.let { "v${it.version}" } ?: "nothing"}; " +
                "fetching v${choice.release.version} because ${choice.reason.words}",
        )
        if (!delivery.fetch(choice, inHand)) {
            val next = choose(emptyList())
            note("v${choice.release.version} could not be finished; fetching v${next.release.version} instead")
            delivery.fetch(next, inHand)
        }
    }

    private fun note(line: String) {
        lastTap = line
        Diag.log(TAG, "dewidebug update tapped: $line")
        FirstUses.note(FirstUses.Feature.UPDATE_ASKED_AT_THE_TAP, "a tap on the banner", line)
    }

    private suspend fun askGitHub(): String? {
        val asked = scope.async {
            runCatching { check.lookUp("the update was tapped") }
                .getOrElse { Checked(check.status.value, it.toString()) }
        }
        val checked = withTimeoutOrNull(waitAtMost) { asked.await() } ?: return "nothing within $waitAtMost"
        return checked.problem
    }

    private companion object {
        const val TAG = "update"
        val ANSWER_WITHIN = 8.seconds
    }
}

private fun newerNote(now: UpdateInstall, latest: Release): String? = when {
    now is UpdateInstall.Downloading && latest.version > now.release.version ->
        "dewidebug v${latest.version} is out while v${now.release.version} is downloading " +
            "(${now.percent ?: "?"}%): that one is finished first, then the newer one is offered"
    now is UpdateInstall.Ready && latest.version > now.release.version ->
        "dewidebug v${latest.version} is out while v${now.release.version} is ready: both are offered"
    else -> null
}
