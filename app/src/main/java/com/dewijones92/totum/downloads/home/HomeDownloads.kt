package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomeHeard
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobFolds
import com.dewijones92.totum.data.home.HomeJobRequest
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeJobsApi
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.home.HomeView
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.data.home.busy
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.StorageUsage
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.settings.DownloadChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

interface HomeNotices {
    fun started(title: String)
    fun started(title: String, id: MediaItemId) = started(title)
    fun ready(title: String)
    fun refused(title: String, why: String)
    fun problem(key: String, text: String)
    fun uploading(title: String, percent: Int?) = Unit
    fun uploadStopped(title: String) = Unit
    fun noRoomOnPhone(title: String, needsBytes: Long, hasBytes: Long) = Unit
}

object NoHomeNotices : HomeNotices {
    override fun started(title: String) = Unit
    override fun ready(title: String) = Unit
    override fun problem(key: String, text: String) = Unit
    override fun refused(title: String, why: String) = Unit
}

class PhoneSide(
    val youTubeTokens: suspend () -> OAuthTokens?,
    val decoders: () -> List<PhoneDecoder>,
    val unmetered: () -> Boolean,
    val copyOnWifi: () -> Boolean = { false },
    val kept: KeptAtHome = InMemoryKeptAtHome(),
    val moving: KeptAtHome = InMemoryKeptAtHome(),
    val identity: suspend () -> Requester = { Requester("unknown", "This phone") },
    val movingToPhone: KeptAtHome = InMemoryKeptAtHome(),
    val freeBytes: () -> Long? = { null },
)

class Pacing(
    val pollMs: Long = POLL_MS,
    val idleMs: Long = IDLE_MS,
    val refreshWhen: Flow<*>? = null,
) {
    private companion object {
        const val POLL_MS = 2_000L
        const val IDLE_MS = 10 * 60_000L
    }
}

@Suppress("TooManyFunctions")
class HomeDownloads(
    private val client: HomeJobsApi?,
    private val phone: PhoneSide,
    downloads: DownloadManager,
    operations: Operations,
    private val notices: HomeNotices,
    private val scope: CoroutineScope,
    private val pacing: Pacing = Pacing(),
    private val memory: HomeMemory = HomeMemory(),
) {
    private val saver = LastHeardSaver(memory)
    private val viewLock = Mutex()
    private val heardNow = MutableStateFlow<HomeHeard>(HomeHeard.Never)
    val heard: StateFlow<HomeHeard> = heardNow.asStateFlow()
    private val viewing = MutableStateFlow(HomeView.EMPTY)
    val view: StateFlow<HomeView> = viewing.asStateFlow()
    private val known = MutableStateFlow<Map<MediaItemId, HomeJob>>(emptyMap())
    val jobs: StateFlow<Map<MediaItemId, HomeJob>> = known.asStateFlow()
    private val read = MutableStateFlow<Map<MediaItemId, HomeJob>?>(null)
    val jobsRead: StateFlow<Map<MediaItemId, HomeJob>?> = read.asStateFlow()
    private val shown = MutableStateFlow<List<HomeJob>>(emptyList())
    val rows: StateFlow<List<HomeJob>> = shown.asStateFlow()
    private val shownRead = MutableStateFlow<List<HomeJob>?>(null)
    val rowsRead: StateFlow<List<HomeJob>?> = shownRead.asStateFlow()
    private var lastFold: String? = null
    private val status = HomeStatus(notices)
    val problems: StateFlow<List<HomeProblem>> get() = status.problems
    val storage: StateFlow<StorageUsage?> get() = status.storage
    val available: Boolean get() = client != null

    private val follower = HomeFollower(
        known,
        downloads,
        HomeReporting(operations, notices) { id -> cancelRunning(listOf(id), "the progress strip") },
        phone,
        scope,
    )
    private val phoneDownloads = downloads
    val kept: StateFlow<Set<String>> get() = phone.kept.ids
    private val handover =
        SignInHandover(phone.youTubeTokens, phone.identity) { text -> notices.problem("youtube-owner", text) }
    private val jobsLog = JobsLog()
    private var uploadLimitBytes = 0L
    private val wake = Channel<String>(Channel.CONFLATED)
    private val moves = HomeMoves(phone.moving) { deleteOnPhoneOnly(it) }
    private val uploader = PhoneUploads(client, operations, notices, moves) { refresh(it) }
    private val phoneMoves = PhoneMoves(phone.movingToPhone, { cancel(it) })

    fun watch() {
        if (client == null) return
        scope.launch { showLastHeard() }
        scope.launch {
            phoneDownloads.observeDownloads().collect {
                if (read.value != null) phoneMoves.settle(known.value, it)
            }
        }
        scope.launch {
            var why = "tick"
            while (true) {
                refresh(why)
                val pause = if (known.value.values.any { it.busy }) pacing.pollMs else pacing.idleMs
                why = withTimeoutOrNull(pause) { wake.receive() } ?: "tick"
            }
        }
        pacing.refreshWhen?.let { changes -> scope.launch { changes.collect { refresh("network changed") } } }
    }

    fun start(item: PlayableItem, choice: DownloadChoice?, automatic: Boolean = false) {
        val home = client ?: return Diag.warn(TAG, "\"${item.item.title}\": no home server; not sent home")
        if (!automatic) phoneDownloads.forgetCancelled(listOf(item.item.id))
        scope.launch {
            if (item.handle is PlayHandle.Video) handover.ensure(home)
            val request = HomeJobRequest(
                item.toBackup(),
                audioOnly = choice == DownloadChoice.Sound,
                maxHeight = (choice as? DownloadChoice.Video)?.maxHeight,
                decoders = phone.decoders(),
            )
            Diag.log(TAG, "\"${item.item.title}\": sending home as ${choice?.stored ?: "the whole file"}")
            when (val answer = home.start(request)) {
                is HomeAnswer.Ok -> {
                    notices.started(ItemShields.titleOf(item.item), item.item.id)
                    refresh("started ${answer.value}")
                    wake.trySend("following ${answer.value}")
                }
                is HomeAnswer.No -> {
                    moves.refused(item.item)
                    Diag.warn(
                        TAG,
                        "\"${item.item.title}\": the home server refused (${answer.reason}) " +
                            "[choice=${choice?.stored} decoders=${phone.decoders().size}]; nothing is downloaded " +
                            "and nothing falls back to the phone by itself, only asking again on 📱 would fetch it",
                    )
                    notices.refused(ItemShields.titleOf(item.item), answer.reason)
                }
            }
        }
    }

    fun atHome(item: PlayableItem): HomeCopy? {
        val home = client ?: return null
        val job = known.value[item.item.id]?.takeIf { it.state == HomeJobState.DONE } ?: return null
        return HomeCopy(home.fileUrl(job.id), job.audioOnly)
    }

    fun cancel(id: MediaItemId) = act("cancel", id) { client?.cancel(it) }

    fun runningAmong(ids: Collection<MediaItemId>): List<MediaItemId> =
        ids.filter { known.value[it]?.busy == true }

    fun cancelRunning(ids: Collection<MediaItemId>, why: String) {
        val running = runningAmong(ids)
        if (running.isEmpty()) {
            Diag.log(
                TAG,
                "dewidebug cancel at home ($why): none of ${ids.size} item(s) is running at home, nothing sent"
            )
            return
        }
        phoneDownloads.rememberCancelled(running)
        scope.launch {
            val answers = running.map { id -> id to client?.cancel(id.value) }
            val tally = answers.groupingBy { it.second.toString() }.eachCount()
            Diag.log(
                TAG,
                "dewidebug cancel at home ($why): ${running.size} of ${ids.size} item(s) running at home; " +
                    tally.entries.joinToString { "${it.value}x ${it.key}" },
            )
            refresh("cancel ($why)")
            wake.trySend("after cancel ($why)")
        }
    }

    val copiesByItself: Boolean get() = phone.copyOnWifi()

    fun copyNow(id: MediaItemId, wifiOnly: Boolean = false) {
        val job = known.value[id]?.takeIf { it.state == HomeJobState.DONE } ?: return
        val item = job.item.toPlayable() ?: return
        if (!roomOnPhoneFor(job)) return
        phone.kept.release(id.value)
        Diag.log(
            TAG,
            "\"${job.item.title}\": copy to the phone now (" +
                if (wifiOnly) "asked by trip mode; Wi-Fi only, retries included)" else "asked; whatever the network)",
        )
        scope.launch {
            if (wifiOnly) phoneDownloads.markWifiOnly(id)
            phoneDownloads.download(item, audioOnly = job.audioOnly)
        }
    }

    private fun roomOnPhoneFor(job: HomeJob): Boolean {
        val needs = job.totalBytes ?: job.bytes
        val has = phone.freeBytes()
        if (has == null) {
            Diag.log(TAG, "\"${job.item.title}\": the phone's free space is unknown; copying without a space check")
            return true
        }
        if (has >= needs) return true
        Diag.warn(TAG, "\"${job.item.title}\": not copied to the phone, it needs ${needs}B and has ${has}B free")
        notices.noRoomOnPhone(job.item.title, needs, has)
        return false
    }

    fun moveToPhone(id: MediaItemId) {
        val job = known.value[id]?.takeIf { it.state == HomeJobState.DONE }
            ?: return Diag.warn(TAG, "${id.value}: not moved to the phone, home has no finished file for it")
        val item = job.item.toPlayable() ?: return Diag.warn(TAG, "${id.value}: not moved, its item cannot be rebuilt")
        if (!roomOnPhoneFor(job)) return
        phone.kept.release(id.value)
        phoneMoves.begin(id)
        Diag.log(
            TAG,
            "\"${job.item.title}\": moving from home to the phone; the copy at home is deleted only once the " +
                "phone's has landed with the same size (${job.totalBytes ?: job.bytes}B, audioOnly=${job.audioOnly})",
        )
        scope.launch { phoneDownloads.download(item, audioOnly = job.audioOnly) }
    }

    fun sendFromPhone(id: MediaItemId, move: Boolean) {
        scope.launch {
            val copy = phoneDownloads.observeDownloaded().first().firstOrNull { it.item.id == id }
            if (copy == null) {
                Diag.warn(TAG, "${id.value}: not on the phone, so nothing to ${if (move) "move" else "copy"} home")
                return@launch
            }
            if (move) moves.begin(id) else moves.copyOnly(id)
            val variant = if (copy.audioOnly) "sound" else "video"
            val file = File(copy.localPath).takeIf { it.isFile }
            val how = if (file != null) "by sending the file" else "by asking the Pi to fetch it from the web"
            Diag.log(
                TAG,
                "\"${copy.item.title}\": ${if (move) "moving" else "copying"} the phone's $variant copy to the Pi " +
                    "$how (file ${copy.localPath} ${if (file != null) "is there" else "is not there"})",
            )
            if (file != null) {
                uploader.send(copy, file, move, uploadLimitBytes)
            } else {
                start(copy.playable, if (copy.audioOnly) DownloadChoice.Sound else DownloadChoice.Video(null))
            }
        }
    }

    fun deleteOnPhoneOnly(id: MediaItemId) {
        phone.kept.keep(id.value)
        Diag.log(TAG, "${id.value}: deleted from the phone only; kept at home and not copied back by itself")
        scope.launch { phoneDownloads.delete(id) }
    }

    fun retry(id: MediaItemId) = act("retry", id) { client?.retry(it) }

    fun forgetAccount() {
        handover.forget()
        scope.launch {
            val by = phone.identity().id
            val answer = client?.forgetAccount(by) ?: return@launch
            Diag.log(TAG, "asked home to forget the YouTube sign-in (as $by): $answer")
            if (answer is HomeAnswer.No) notices.problem("youtube-owner", answer.reason)
        }
    }

    suspend fun refresh(why: String) {
        val home = client ?: return
        when (val answer = home.jobs()) {
            is HomeAnswer.No -> {
                Diag.log(TAG, "jobs not read ($why): ${answer.reason}")
                notHeard(why, answer)
            }
            is HomeAnswer.Ok -> {
                val now = answer.value.jobs.associateBy { MediaItemId(it.id) }
                val oneRowPerFile = HomeJobFolds.rows(now.values)
                heardLive(why, oneRowPerFile)
                saver.heard(now.values)
                jobsLog.line(why, now.values)?.let { Diag.log(TAG, it) }
                logFold(now.values)
                known.value = now
                read.value = now
                shown.value = oneRowPerFile
                shownRead.value = oneRowPerFile
                uploadLimitBytes = answer.value.uploadLimitBytes
                status.read(answer.value.copy(jobs = oneRowPerFile))
                moves.finish(now)
                phoneMoves.settle(now, phoneDownloads.observeDownloads().first())
                follower.followAll(now.values, oneRowPerFile)
            }
        }
    }

    internal suspend fun showLastHeard() {
        val saved = withContext(memory.io) { memory.lastHeard.load() }
        if (saved == null) {
            Diag.log(TAG, "dewidebug no saved list of home jobs, so nothing is shown until home answers")
            return
        }
        viewLock.withLock {
            if (read.value != null || heardNow.value !is HomeHeard.Never) {
                Diag.log(TAG, "dewidebug home answered first, so the list saved at ${saved.atEpochMs} is not shown")
                return
            }
            val heard = HomeHeard.LastHeard(saved.atEpochMs, fromDisk = true)
            heardNow.value = heard
            viewing.value = HomeView(HomeJobFolds.rows(saved.jobs), heard)
            Diag.log(
                TAG,
                "dewidebug showing the list saved at ${saved.atEpochMs} (${saved.jobs.size} job(s)) as last heard, " +
                    "not live, until home answers",
            )
        }
    }

    private suspend fun heardLive(why: String, rows: List<HomeJob>) = viewLock.withLock {
        val live = HomeHeard.Live(memory.clock())
        if (!heardNow.value.isLive) {
            Diag.log(TAG, "dewidebug home heard again ($why); was ${heardNow.value}, now live with ${rows.size} row(s)")
        }
        heardNow.value = live
        viewing.value = HomeView(rows, live)
    }

    private suspend fun notHeard(why: String, answer: HomeAnswer.No) {
        viewLock.withLock {
            val before = heardNow.value
            if (before is HomeHeard.Live) {
                val last = HomeHeard.LastHeard(before.atEpochMs, fromDisk = false)
                heardNow.value = last
                viewing.value = HomeView(viewing.value.jobs, last)
                Diag.log(
                    TAG,
                    "dewidebug home is not live ($why): ${answer.reason} [unreachable=${answer.unreachable} " +
                        "http=${answer.httpCode}]; the ${viewing.value.jobs.size} row(s) shown are as last heard " +
                        "at ${before.atEpochMs}",
                )
            }
        }
        saver.flush("home stopped answering ($why)")
    }

    fun diagnostics(): Map<String, String> {
        val shown = viewing.value
        val state = when (val h = heardNow.value) {
            is HomeHeard.Live -> "live, answered at ${h.atEpochMs}"
            is HomeHeard.LastHeard ->
                "not live, last heard at ${h.atEpochMs} (${if (h.fromDisk) "read from disk" else "kept from this run"})"
            HomeHeard.Never -> "never heard, nothing saved"
        }
        return mapOf(
            "home.heard" to state,
            "home.cachedJobs" to "${shown.jobs.size} row(s) shown, ${if (shown.stale) "as last heard" else "live"}",
        )
    }

    private fun logFold(jobs: Collection<HomeJob>) {
        val now = HomeJobFolds.describe(jobs)
        if (now == lastFold) return
        lastFold = now
        Diag.log(TAG, "dewidebug home dedupe: ${now ?: "no two jobs share a file, so every job is its own row"}")
    }

    private fun act(what: String, id: MediaItemId, call: suspend (String) -> HomeAnswer<Unit>?) {
        if (known.value[id] == null) return
        scope.launch {
            Diag.log(TAG, "$what ${id.value} at home: ${call(id.value)}")
            refresh(what)
            wake.trySend("after $what")
        }
    }
}

internal class JobsLog(private val everyQuietReads: Int = QUIET_READS_PER_LINE) {
    private var shape = ""
    private var quiet = 0

    fun line(why: String, jobs: Collection<HomeJob>): String? {
        val now = jobs.joinToString { it.shape() }
        if (now != shape) {
            val skipped = quiet
            shape = now
            quiet = 0
            val after = if (skipped > 0) " [after $skipped reads where only progress moved]" else ""
            return "jobs ($why): ${jobs.joinToString { it.describe() }}$after"
        }
        quiet++
        if (jobs.isEmpty() || quiet % everyQuietReads != 0) return null
        return "jobs ($why): $quiet reads since the last change, only progress moved: " +
            jobs.joinToString { it.describe() }
    }

    private fun HomeJob.shape(): String =
        "${item.title}=${state.name.lowercase()}" + (retry?.let { " retry ${it.attempt} of ${it.of}" } ?: "")

    private companion object {
        const val QUIET_READS_PER_LINE = 30
    }
}

internal const val TAG = "home"
internal const val PERCENT = 100

internal fun HomeJob.percent(): Int = totalBytes?.takeIf { it > 0 }?.let { (bytes * PERCENT / it).toInt() } ?: 0

internal fun HomeJob.describe(): String =
    "${item.title}=${state.name.lowercase()}${if (busy) " ${percent()}%" else ""}" +
        (retry?.let { " retry ${it.attempt} of ${it.of} at ${it.atEpochMs}" } ?: "")
