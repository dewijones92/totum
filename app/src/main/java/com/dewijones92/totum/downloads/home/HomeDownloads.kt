package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.LogOnChange
import com.dewijones92.totum.data.backup.titleOf
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.DownloadOrigin
import com.dewijones92.totum.data.download.withDownloadOrigin
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomeHeard
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobFolds
import com.dewijones92.totum.data.home.HomeJobList
import com.dewijones92.totum.data.home.HomeJobRequest
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeJobs
import com.dewijones92.totum.data.home.HomeJobsApi
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.home.HomeView
import com.dewijones92.totum.data.home.OutboxEntry
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.data.home.PiRouteMisses
import com.dewijones92.totum.data.home.QueuedJob
import com.dewijones92.totum.data.home.QueuedPhoneSend
import com.dewijones92.totum.data.home.QueuedShare
import com.dewijones92.totum.data.home.busy
import com.dewijones92.totum.data.inbox.InboxSend
import com.dewijones92.totum.data.inbox.PhoneInboxApi
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.domain.DownloadState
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

interface HomeNotices : HomeActNotices {
    fun started(title: String)
    fun started(title: String, id: MediaItemId) = started(title)
    fun ready(title: String)
    fun refused(title: String, why: String)
    fun problem(key: String, text: String)
    fun uploading(title: String, percent: Int?) = Unit
    fun uploadStopped(title: String) = Unit
    fun noRoomOnPhone(title: String, needsBytes: Long, hasBytes: Long) = Unit
    fun waiting(title: String, online: Boolean) = Unit
    fun waitingWords(title: String): String = "⏳ Waiting for home · $title"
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
    val online: () -> Boolean = { true },
    val handedOff: KeptAtHome = InMemoryKeptAtHome(),
)

class Pacing(
    val pollMs: Long = POLL_MS,
    val idleMs: Long = IDLE_MS,
    val refreshWhen: Flow<*>? = null,
    val outboxMs: Long = OUTBOX_MS,
    val screenShown: StateFlow<Boolean> = MutableStateFlow(true),
    val offScreenMs: Long = OFF_SCREEN_MS,
) {
    private companion object {
        const val POLL_MS = 2_000L
        const val IDLE_MS = 10 * 60_000L
        const val OUTBOX_MS = 30_000L
        const val OFF_SCREEN_MS = 15_000L
    }
}

sealed interface Started {
    data class Accepted(val jobId: String) : Started

    data class Held(val becauseOffline: Boolean) : Started

    data class Refused(val reason: String) : Started

    data object NoHomeServer : Started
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
    phoneVersion: String? = null,
    private val misses: PiRouteMisses = PiRouteMisses.process,
    private val onNewerPi: suspend (AppVersion) -> Unit = {},
    private val onPlaylistsNumber: (String?) -> Unit = {},
) {
    private val saver = LastHeardSaver(memory)
    private val outbox = SendOutbox(memory, operations, scope) { notices.waitingWords(it) }
    val waiting: StateFlow<List<OutboxEntry>> get() = outbox.entries
    private val drainLock = Mutex()
    private val unreachable = MutableStateFlow(false)
    var shareSender: (suspend (String) -> Sent)? = null
    var phoneInbox: PhoneInboxApi? = null
    private val viewLock = Mutex()
    private val heardNow = MutableStateFlow<HomeHeard>(HomeHeard.Never)
    val heard: StateFlow<HomeHeard> = heardNow.asStateFlow()
    private val viewing = MutableStateFlow(HomeView.EMPTY)
    val view: StateFlow<HomeView> = viewing.asStateFlow()
    private val known = MutableStateFlow<Map<MediaItemId, HomeJob>>(emptyMap())
    val jobs: StateFlow<Map<MediaItemId, HomeJob>> = known.asStateFlow()
    private val read = MutableStateFlow<Map<MediaItemId, HomeJob>?>(null)
    val jobsRead: StateFlow<Map<MediaItemId, HomeJob>?> = read.asStateFlow()
    private val knows = MutableStateFlow<PiKnowledge>(if (client == null) PiKnowledge.NoPi else PiKnowledge.Asking)
    private var savedListRead = false
    private var askedInVain = false
    val knowledge: StateFlow<PiKnowledge> = knows.asStateFlow()
    private val shown = MutableStateFlow<List<HomeJob>>(emptyList())
    val rows: StateFlow<List<HomeJob>> = shown.asStateFlow()
    private val shownRead = MutableStateFlow<List<HomeJob>?>(null)
    val rowsRead: StateFlow<List<HomeJob>?> = shownRead.asStateFlow()
    private val notYetAtHome: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val takenButNotListed: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val status = HomeStatus(notices, phoneVersion, misses) { scope.launch { onNewerPi(it) } }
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
    private val list = client?.let(::HomeJobList)
    private val wake = Channel<String>(Channel.CONFLATED)
    private val pace = HomePace(pacing, phone.online, TAG)
    private val notReadLog = LogOnChange(TAG)
    private val moves = HomeMoves(phone.moving, notices, downloads) { deleteOnPhoneOnly(it) }
    private val uploader = PhoneUploads(client, operations, notices, moves) { refresh(it) }
    private val phoneMoves = PhoneMoves(phone.movingToPhone, { cancel(it) })
    private val acts = HomeActs(client, jobs, knowledge, notices, scope) { why ->
        refresh(why)
        wake.trySend(why)
    }

    fun watch() {
        if (client == null) return
        scope.launch { showLastHeard() }
        scope.launch {
            outbox.restore()
            outbox.entries.map { it.isNotEmpty() }.distinctUntilChanged().collect { waits ->
                if (waits) wake.trySend("a send waits for home")
            }
        }
        scope.launch {
            phoneDownloads.observeDownloads().collect {
                if (read.value != null) phoneMoves.settle(known.value, it)
            }
        }
        scope.launch {
            var why = "tick"
            while (true) {
                refresh(why)
                val waiting = outbox.entries.value.isNotEmpty() || takenButNotListed.isNotEmpty()
                why = pace.pause(known.value.values.any { it.busy }, waiting, wake)
            }
        }
        pacing.refreshWhen?.let { changes -> scope.launch { changes.collect { wake.trySend("network changed") } } }
        scope.launch {
            misses.routes.collect { if (it.isNotEmpty()) wake.trySend("the Pi did not know a route") }
        }
    }

    fun start(item: PlayableItem, choice: DownloadChoice?, automatic: Boolean = false) {
        if (client != null && !automatic) acts.askedByHand(item.item.id, phoneDownloads)
        scope.launch { sendHome(item, choice, automatic) }
    }

    suspend fun startNow(item: PlayableItem, choice: DownloadChoice?, automatic: Boolean = false): Started {
        if (client != null && !automatic) acts.askedByHand(item.item.id, phoneDownloads)
        return sendHome(item, choice, automatic)
    }

    /** The wish is noted when it is made and not here, as a cancel can come before this has its turn. */
    private suspend fun sendHome(item: PlayableItem, choice: DownloadChoice?, automatic: Boolean): Started {
        val home = client ?: run {
            Diag.warn(TAG, "\"${item.item.title}\": no home server; not sent home")
            return Started.NoHomeServer
        }
        if (item.handle is PlayHandle.Video) handover.ensure(home)
        val request = HomeJobRequest(
            item.toBackup(),
            audioOnly = choice == DownloadChoice.Sound,
            maxHeight = (choice as? DownloadChoice.Video)?.maxHeight,
            decoders = phone.decoders(),
            byHand = !automatic,
        )
        Diag.log(TAG, "\"${item.item.title}\": sending home as ${choice?.stored ?: "the whole file"}")
        return when (val answer = home.start(request)) {
            is HomeAnswer.Ok -> {
                outbox.remove(item.item.id.value, "home accepted a fresh send of it as job ${answer.value}")
                notices.started(ItemShields.titleOf(item.item), item.item.id)
                refresh("started ${answer.value}")
                askSoonFor(answer.value)
                wake.trySend("following ${answer.value}")
                Started.Accepted(answer.value)
            }
            is HomeAnswer.No -> {
                val holdIt = answer.unreachable && !automatic
                if (holdIt) hold(item, request, answer) else refusedAtHome(item, choice, answer)
            }
        }
    }

    private fun askSoonFor(jobId: String) {
        if (MediaItemId(jobId) in known.value) return
        takenButNotListed += jobId
        Diag.log(
            TAG,
            "dewidebug home took job $jobId, which no list read since then shows, so home is asked every " +
                "${pacing.outboxMs}ms until a list is read, not every ${pacing.idleMs}ms",
        )
    }

    private fun refusedAtHome(item: PlayableItem, choice: DownloadChoice?, answer: HomeAnswer.No): Started {
        moves.refused(item.item)
        Diag.warn(
            TAG,
            "\"${item.item.title}\": the home server refused (${answer.reason}) " +
                "[choice=${choice?.stored} decoders=${phone.decoders().size} unreachable=${answer.unreachable}]; " +
                "nothing is downloaded and nothing falls back to the phone by itself, only asking again on 📱 " +
                "would fetch it",
        )
        notices.refused(ItemShields.titleOf(item.item), answer.reason)
        return Started.Refused(answer.reason)
    }

    private suspend fun hold(item: PlayableItem, request: HomeJobRequest, answer: HomeAnswer.No): Started {
        val online = phone.online()
        val entry = QueuedJob(item.item.id.value, item.item.title, memory.clock(), request)
        outbox.add(entry, "home did not answer (${answer.reason}) [phoneOnline=$online]")
        notices.waiting(ItemShields.titleOf(item.item), online)
        return Started.Held(becauseOffline = !online)
    }

    suspend fun unreachableNow(): Boolean {
        refresh("probe before holding a shared link")
        return unreachable.value
    }

    suspend fun sendToPhone(send: InboxSend, title: String, toLabel: String): Started {
        val api = phoneInbox ?: return Started.NoHomeServer
        return when (val answer = api.send(send)) {
            is HomeAnswer.Ok -> {
                Diag.log(
                    TAG,
                    "dewidebug send to phone: ${send.items.size} item(s) to $toLabel " +
                        "[sendId=${send.sendId}] taken by the Pi",
                )
                Started.Accepted(send.sendId)
            }
            is HomeAnswer.No -> if (answer.unreachable) {
                val online = phone.online()
                val entry = QueuedPhoneSend("send:${send.sendId}", title, memory.clock(), send, toLabel)
                outbox.add(entry, "the Pi did not answer a send to $toLabel (${answer.reason}) [phoneOnline=$online]")
                notices.waiting(title, online)
                Started.Held(becauseOffline = !online)
            } else {
                Diag.warn(
                    TAG,
                    "dewidebug send to phone: the Pi refused ${send.items.size} item(s) to $toLabel: ${answer.reason}"
                )
                Started.Refused(answer.reason)
            }
        }
    }

    suspend fun holdShared(text: String, title: String): Started.Held {
        val online = phone.online()
        outbox.add(QueuedShare("share:${text.hashCode()}", title, memory.clock(), text), "home could not be reached")
        notices.waiting(title, online)
        return Started.Held(becauseOffline = !online)
    }

    fun withdraw(key: String) {
        scope.launch {
            outbox.remove(key, "it was withdrawn from the Downloads list")
            if (key in phone.handedOff.ids.value) {
                phone.handedOff.release(key)
                Diag.log(
                    TAG,
                    "dewidebug hand-off: $key withdrawn from the Downloads list, so its hand-off record is released"
                )
            }
            notYetAtHome.remove(key)
        }
    }

    fun handOff(item: PlayableItem, choice: DownloadChoice, why: String) {
        val id = item.item.id
        scope.launch {
            Diag.log(
                TAG,
                "dewidebug hand-off: \"${item.item.title}\" [id=${id.value}] could not finish on the phone ($why); " +
                    "asking home to download it instead as ${choice.stored} [phoneOnline=${phone.online()} " +
                    "lastHomeAnswerUnreachable=${unreachable.value}]",
            )
            phone.handedOff.keep(id.value)
            when (val started = startNow(item, choice)) {
                is Started.Accepted, is Started.Held -> Diag.log(
                    TAG,
                    "dewidebug hand-off: \"${item.item.title}\" -> $started; the phone's row goes with the job",
                )
                is Started.Refused, Started.NoHomeServer -> {
                    phone.handedOff.release(id.value)
                    notYetAtHome.remove(id.value)
                    Diag.warn(
                        TAG,
                        "dewidebug hand-off: \"${item.item.title}\" -> $started; the phone's row stays as it was",
                    )
                }
            }
        }
    }

    private suspend fun settleHandOffs(jobs: Map<MediaItemId, HomeJob>) {
        val pending = phone.handedOff.ids.value
        if (pending.isEmpty()) return
        val onPhone = phoneDownloads.observeDownloads().first()
        pending.forEach { raw ->
            val id = MediaItemId(raw)
            val job = jobs[id]
            if (job == null) {
                if (notYetAtHome.add(raw)) {
                    Diag.log(
                        TAG,
                        "dewidebug hand-off: $raw is not a job at home yet, so the phone's row stays " +
                            "(said once; the next line about it is when it is listed or withdrawn)",
                    )
                }
                return@forEach
            }
            notYetAtHome.remove(raw)
            phone.handedOff.release(raw)
            val here = onPhone[id]
            if (here is DownloadState.Downloaded) {
                Diag.log(TAG, "dewidebug hand-off: $raw finished on the phone meanwhile; both copies are kept")
                return@forEach
            }
            Diag.log(
                TAG,
                "dewidebug hand-off settled: home has $raw as ${job.state}; the phone's " +
                    "${here?.javaClass?.simpleName} row is removed and ${whereTheFileIs(job.state)}",
            )
            deleteOnPhoneOnly(id)
        }
    }

    private suspend fun drainOutbox(why: String) {
        val home = client ?: return
        outbox.restore()
        if (outbox.entries.value.isEmpty() || !drainLock.tryLock()) return
        try {
            if (!phone.online()) {
                Diag.log(TAG, "dewidebug outbox: ${outbox.entries.value.size} waiting, not sent: the phone is offline")
                return
            }
            for (entry in outbox.entries.value) {
                if (!deliver(home, entry, why)) break
            }
        } finally {
            drainLock.unlock()
        }
    }

    private suspend fun deliver(home: HomeJobsApi, entry: OutboxEntry, why: String): Boolean = when (entry) {
        is QueuedJob -> deliverJob(home, entry, why)
        is QueuedShare -> deliverShare(entry, why)
        is QueuedPhoneSend -> deliverPhoneSend(entry, why)
    }

    private suspend fun deliverPhoneSend(entry: QueuedPhoneSend, why: String): Boolean {
        val api = phoneInbox
        if (api == null) {
            Diag.warn(TAG, "dewidebug outbox: \"${entry.title}\" kept, nothing is wired to send to phones ($why)")
            return true
        }
        Diag.log(
            TAG,
            "dewidebug outbox: sending ${entry.send.items.size} item(s) to ${entry.toLabel} " +
                "[sendId=${entry.send.sendId}] " +
                "($why); the Pi keeps one message per sendId, so a resend is safe",
        )
        return when (val answer = api.send(entry.send)) {
            is HomeAnswer.Ok -> {
                outbox.remove(entry.key, "the Pi took the send to ${entry.toLabel}")
                true
            }
            is HomeAnswer.No -> if (answer.unreachable) {
                Diag.log(
                    TAG,
                    "dewidebug outbox: \"${entry.title}\" stays waiting, home did not answer (${answer.reason})"
                )
                false
            } else {
                outbox.remove(entry.key, "the Pi refused it: ${answer.reason}")
                notices.refused(entry.title, answer.reason)
                true
            }
        }
    }

    private suspend fun deliverJob(home: HomeJobsApi, entry: QueuedJob, why: String): Boolean {
        val playable = entry.request.item.toPlayable()
        if (playable?.handle is PlayHandle.Video) handover.ensure(home)
        Diag.log(
            TAG,
            "dewidebug outbox: sending \"${entry.title}\" [key=${entry.key}] home ($why), queued at " +
                "${entry.queuedAtEpochMs}; the Pi keeps one job per item id, so a resend is safe",
        )
        return when (val answer = home.start(entry.request)) {
            is HomeAnswer.Ok -> {
                outbox.remove(entry.key, "home accepted it as job ${answer.value}")
                notices.started(ItemShields.titleOf(entry.request.item), MediaItemId(entry.key))
                refresh("outbox sent ${answer.value}")
                askSoonFor(answer.value)
                wake.trySend("following ${answer.value}")
                true
            }
            is HomeAnswer.No -> if (answer.unreachable) {
                Diag.log(
                    TAG,
                    "dewidebug outbox: \"${entry.title}\" stays waiting, home still did not answer " +
                        "(${answer.reason}); ${outbox.entries.value.size} waiting",
                )
                false
            } else {
                outbox.remove(entry.key, "home refused it: ${answer.reason}")
                playable?.let { moves.refused(it.item) }
                notices.refused(ItemShields.titleOf(entry.request.item), answer.reason)
                true
            }
        }
    }

    private suspend fun deliverShare(entry: QueuedShare, why: String): Boolean {
        val sender = shareSender
        if (sender == null) {
            Diag.warn(TAG, "dewidebug outbox: \"${entry.title}\" kept, nothing is wired to send shared links ($why)")
            return true
        }
        return when (val sent = sender(entry.text)) {
            is Sent.Waiting -> false
            is Sent.Refused -> {
                outbox.remove(entry.key, "home refused it: ${sent.why.words}")
                notices.refused(entry.title, sent.why.words)
                true
            }
            else -> {
                outbox.remove(entry.key, "it was sent home as $sent")
                true
            }
        }
    }

    fun atHome(item: PlayableItem): HomeCopy? {
        val home = client ?: return null
        val job = known.value[item.item.id]?.takeIf { it.state == HomeJobState.DONE } ?: return null
        return HomeCopy(home.fileUrl(job.id), job.audioOnly, job.height)
    }

    fun heardOf(id: MediaItemId): HomeJob? = acts.heardOf(id)

    fun cancel(id: MediaItemId) = acts.delete(id)

    fun runningAmong(ids: Collection<MediaItemId>): List<MediaItemId> = acts.runningAmong(ids)

    fun cancelRunning(ids: Collection<MediaItemId>, why: String) =
        acts.cancelRunning(ids, why, phoneDownloads)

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
            val origin = if (wifiOnly) DownloadOrigin.WIFI_ONLY else DownloadOrigin.HAND
            withDownloadOrigin(origin) { phoneDownloads.download(item, audioOnly = job.audioOnly) }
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

    fun sendPhoneFile(item: PlayableItem) {
        scope.launch {
            uploader.copyPhoneFile(item, { known.value[it]?.state == HomeJobState.DONE }, uploadLimitBytes)
        }
    }

    fun deleteOnPhoneOnly(id: MediaItemId) {
        phone.kept.keep(id.value)
        Diag.log(TAG, "${id.value}: deleted from the phone only; kept at home and not copied back by itself")
        scope.launch { phoneDownloads.delete(id) }
    }

    fun retry(id: MediaItemId) = acts.retry(listOf(id), oneOfMany = false)

    fun retryMany(ids: Collection<MediaItemId>) = acts.retry(ids, oneOfMany = true)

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
        when (val answer = list?.read { show(why, it) } ?: return) {
            is HomeAnswer.No -> {
                pace.missedOne()
                notReadLog.log("jobs", answer.reason, "jobs not read ($why): ${answer.reason}")
                unreachable.value = answer.unreachable
                notHeard(why, answer)
            }
            is HomeAnswer.Ok -> {
                if (pace.answeredDuringASlowSleep()) wake.trySend("home answers again ($why)")
                unreachable.value = false
                answer.value?.let { followUp(it) }
                drainOutbox("home answered ($why)")
            }
        }
    }

    private suspend fun show(why: String, answer: HomeJobs): Shown {
        val now = answer.jobs.associateBy { MediaItemId(it.id) }
        val oneRowPerFile = HomeJobFolds.rows(now.values)
        heardLive(why, oneRowPerFile)
        saver.heard(now.values)
        jobsLog.line(why, now.values)?.let { Diag.log(TAG, it) }
        jobsLog.foldLine(now.values)?.let { Diag.log(TAG, it) }
        known.value = now
        takenButNotListed.clear()
        knows.value = PiKnowledge.Heard(now, fromDisk = false)
        read.value = now
        shown.value = oneRowPerFile
        shownRead.value = oneRowPerFile
        uploadLimitBytes = answer.uploadLimitBytes
        status.read(answer.copy(jobs = oneRowPerFile))
        onPlaylistsNumber(answer.playlists)
        return Shown(now, oneRowPerFile)
    }

    private suspend fun followUp(heard: Shown) {
        val onPhone = phoneDownloads.observeDownloads().first()
        moves.finish(heard.jobs, onPhone)
        phoneMoves.settle(heard.jobs, onPhone)
        settleHandOffs(heard.jobs)
        follower.followAll(heard.jobs.values, heard.rows)
    }

    internal suspend fun showLastHeard() {
        val saved = withContext(memory.io) { memory.lastHeard.load() }
        if (saved == null) {
            Diag.log(TAG, "dewidebug no saved list of home jobs, so nothing is shown until home answers")
            viewLock.withLock {
                savedListRead = true
                stopWaitingForAnAnswer()
            }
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
            knows.value = PiKnowledge.Heard(
                saved.jobs.associateBy { MediaItemId(it.id) },
                fromDisk = true,
                stillAsking = !askedInVain,
            )
            Diag.log(
                TAG,
                "dewidebug showing the list saved at ${saved.atEpochMs} (${saved.jobs.size} job(s)) as last heard, " +
                    "not live, until home answers",
            )
        }
    }

    private fun stopWaitingForAnAnswer() {
        val asked = knows.value
        if (!askedInVain) return
        if (asked is PiKnowledge.Heard) knows.value = asked.copy(stillAsking = false)
        if (asked == PiKnowledge.Asking && savedListRead) {
            knows.value = PiKnowledge.NotHeard
            Diag.log(TAG, "home did not answer and no list is saved, so what is on the Pi is not known")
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
            askedInVain = true
            stopWaitingForAnAnswer()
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
            "home.jobListAnswers" to (client?.listCounts() ?: "no home server"),
            "home.lastAnswerUnreachable" to unreachable.value.toString(),
            "home.phoneOnline" to phone.online().toString(),
            "home.handedOff" to phone.handedOff.ids.value.joinToString().ifEmpty { "none waiting" },
            "home.outbox" to outbox.words(),
        )
    }
}

private class Shown(val jobs: Map<MediaItemId, HomeJob>, val rows: List<HomeJob>)

internal class JobsLog(private val everyQuietReads: Int = QUIET_READS_PER_LINE) {
    private var shape = ""
    private var quiet = 0
    private var fold: String? = null

    fun foldLine(jobs: Collection<HomeJob>): String? {
        val now = HomeJobFolds.describe(jobs)
        if (now == fold) return null
        fold = now
        return "dewidebug home dedupe: ${now ?: "no two jobs share a file, so every job is its own row"}"
    }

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

internal fun whereTheFileIs(state: HomeJobState): String = when (state) {
    HomeJobState.DONE -> "the file is at home"
    HomeJobState.WAITING, HomeJobState.DOWNLOADING -> "home is still fetching it, so the file will be at home"
    HomeJobState.FAILED -> "home failed to fetch it, so there is no file at home"
}

internal fun HomeJob.percent(): Int = totalBytes?.takeIf { it > 0 }?.let { (bytes * PERCENT / it).toInt() } ?: 0

internal fun HomeJob.describe(): String =
    "${item.title}=${state.name.lowercase()}${if (busy) " ${percent()}%" else ""}" +
        (retry?.let { " retry ${it.attempt} of ${it.of} at ${it.atEpochMs}" } ?: "")
