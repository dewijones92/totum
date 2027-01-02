package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.BuildInfo
import com.dewijones92.totum.cli.serve.filing.LibraryFiler
import com.dewijones92.totum.cli.serve.filing.MoveJournal
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.common.YoungStreamUrl
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.download.DefaultDownloadManager
import com.dewijones92.totum.data.download.DownloadOrigin
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.download.RetryPlan
import com.dewijones92.totum.data.download.kept
import com.dewijones92.totum.data.download.withDownloadOrigin
import com.dewijones92.totum.data.home.AccountHandover
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobRequest
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeJobs
import com.dewijones92.totum.data.home.HomeRetry
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.data.net.OkHttpTextFetcher
import com.dewijones92.totum.data.sponsorblock.SegmentLookup
import com.dewijones92.totum.data.sponsorblock.SponsorBlockSegmentSource
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.transcript.TranscriptLoader
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.TorrentIds
import com.dewijones92.totum.domain.isOnThisPhone
import com.dewijones92.totum.domain.isTorrent
import com.dewijones92.totum.domain.sizeText
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.AccessTokenResult
import com.dewijones92.totum.innertube.auth.HttpYouTubeAuth
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.browse.InnerTubeClient
import com.dewijones92.totum.innertube.history.HttpYouTubeWatchHistory
import com.dewijones92.totum.innertube.history.YouTubeWatchHistory
import com.dewijones92.totum.innertube.player.HttpEmbedHostFlagsSource
import com.dewijones92.totum.innertube.player.HttpSignatureTimestampSource
import com.dewijones92.totum.innertube.player.HttpVisitorIdSource
import com.dewijones92.totum.innertube.player.MemoisedNSolver
import com.dewijones92.totum.innertube.player.NSolver
import com.dewijones92.totum.innertube.player.SignatureSolver
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.CastRung
import com.dewijones92.totum.playback.cast.LocalManifests
import com.dewijones92.totum.playback.cast.MediaTools
import com.dewijones92.totum.playback.cast.SharedAddress
import com.dewijones92.totum.playback.cast.TvSubtitles
import com.dewijones92.totum.playback.cast.VideoHeightProbe
import com.dewijones92.totum.polite.Politeness
import com.dewijones92.totum.video.EmbeddedPlayer
import com.dewijones92.totum.video.FileLookupStore
import com.dewijones92.totum.video.InnerTubePlayerStreams
import com.dewijones92.totum.video.LiveStreamManifest
import com.dewijones92.totum.video.PhoneCodecs
import com.dewijones92.totum.video.ResolveHandOver
import com.dewijones92.totum.video.SabrRoute
import com.dewijones92.totum.video.SignedInTvPlayer
import com.dewijones92.totum.video.StreamStatus
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.video.solvingChallenges
import com.dewijones92.totum.video.videoAndPodcastDownloads
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.process.ProcessYtDlpEngine
import com.dewijones92.totum.ytdlp.rescue.RescueWatchingEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal sealed interface Started {
    data class Accepted(val id: String) : Started
    data class Refused(val why: String) : Started
}

internal sealed interface Received {
    data class Stored(val bytes: Long) : Received
    data class Refused(val code: Int, val why: String) : Received
}

internal interface Home {
    suspend fun start(request: HomeJobRequest): Started
    suspend fun jobs(since: String? = null): HomeJobs
    suspend fun cancel(id: String)
    suspend fun retry(id: String, oneOfMany: Boolean)
    suspend fun fileOf(id: String): File?
    suspend fun receive(id: String, audioOnly: Boolean, declaredBytes: Long, body: InputStream): Received
    suspend fun signIn(handover: AccountHandover): Admission
    suspend fun signOut(by: String?): Admission
}

@Suppress("TooManyFunctions")
internal class HomeDownloads(
    val dataDir: File,
    private val downloadDir: File,
    private val scope: CoroutineScope,
    private val rewrites: Rewrites = Rewrites(emptyList()),
    private val freeFloorBytes: Long = FREE_FLOOR_BYTES,
    private val filer: LibraryFiler? = null,
    private val health: HomeHealth? = null,
    private val polite: Politeness,
    rawEngine: YtDlpEngine = ProcessYtDlpEngine(),
    transport: Interceptor? = null,
    posterFor: suspend (String) -> String? = { null },
    readTimeoutS: Long = READ_TIMEOUT_S,
    private val torrentReadTimeoutS: Long = TORRENT_READ_TIMEOUT_S,
    private val mediaTools: MediaTools? = null,
    private val finished: FinishedFiles = FinishedFiles(),
    clock: () -> Long = System::currentTimeMillis,
    private val mayReach: (InetAddress) -> Boolean = ::isOutside,
) : Home {
    private val http = polite.gated(OkHttpClient.Builder().readTimeout(readTimeoutS, TimeUnit.SECONDS))
        .apply { transport?.let(::addInterceptor) }.build()
    private val torrentHttp = http.newBuilder().readTimeout(torrentReadTimeoutS, TimeUnit.SECONDS).build()

    @Volatile
    var itemsPlayingOnTargets: suspend () -> Set<String> = { emptySet() }

    @Volatile
    var playlistsNumber: () -> String? = { null }
    private val torrServer = TorrServerReset(http, ::otherFilesOfTorrentInUse)
    private val engine: YtDlpEngine = polite.gated(RescueWatchingEngine.forSystemYtDlp(rawEngine))
    private val tokens = FileTokenStore(File(dataDir, "youtube.json"))
    private val ownership = YouTubeOwnership(File(dataDir, "youtube-owner.json"))
    private val account = YouTubeAccount(HttpYouTubeAuth(http), tokens)
    private val innerTube = InnerTubeClient(http, accountToken = {
        (account.accessToken() as? AccessTokenResult.Available)?.token
    })
    private val stamps = HttpSignatureTimestampSource(http)
    private val nSolver = MemoisedNSolver(NSolver { challenges, playerUrl -> engine.solveN(challenges, playerUrl) })
    private val signatures = SignatureSolver(engine::solveSignatures)
    private val embedded = EmbeddedPlayer(innerTube, HttpVisitorIdSource(http), HttpEmbedHostFlagsSource(http), stamps)
    private val sponsorBlock = SponsorBlockSegmentSource(OkHttpTextFetcher(http)) { emptySet() }
    private val lookups = FileLookupStore(File(dataDir, "lookups"))
    private val handOver = ResolveHandOver(lookups)
    private val streamStatus = StreamStatus(http)
    private val decodersFile = File(dataDir, "decoders.json")
    private val decodersOf = ConcurrentHashMap<String, List<PhoneDecoder>>(loadDecoders(decodersFile))
    private val resolvers = ConcurrentHashMap<List<PhoneDecoder>, VideoResolver>()

    private val store = JsonDownloadStore(File(dataDir, "downloads.json"))

    private val holds = JellyfinHolds(filer?.lookup(), store, downloadDir, clock)

    private val manager: DefaultDownloadManager = DefaultDownloadManager(
        downloadDir = downloadDir,
        store = store,
        strategy = object : DownloadStrategy {
            override fun download(item: PlayableItem, target: File, audioOnly: Boolean) =
                strategyFor(item).download(item.fetchedAt(), target, audioOnly)

            override fun download(item: PlayableItem, target: File, audioOnly: Boolean, maxHeight: Int?) =
                strategyFor(item).download(item.fetchedAt(), target, audioOnly, maxHeight)
        },
        scope = scope,
        mayDelete = holds::ownsFile,
        heightOf = { file -> mediaTools?.let { withContext(Dispatchers.IO) { VideoHeightProbe(it).heightOf(file) } } },
        disk = Dispatchers.IO,
    )

    private val posters = PosterRepair(store, posterFor)

    init {
        HomeFiling(
            store,
            downloadDir,
            filer,
            mediaTools,
            MoveJournal.inDataDir(dataDir),
            MoveJournal.ofFilings(dataDir),
        )
            .start(scope, manager.observeRecords())
        scope.launch { posters.repair(manager.observeRecords().first()) }
    }

    private suspend fun otherFilesOfTorrentInUse(hash: String, exceptItemId: String): List<String> {
        fun sameTorrent(id: String) = id != exceptItemId && TorrentIds.hashOf(id) == hash.lowercase()
        val downloading = manager.observeRecords().first()
            .filter { it.state is DownloadState.Downloading && sameTorrent(it.item.item.id.value) }
            .map { it.item.item.id.value }
        val playing = itemsPlayingOnTargets().filter(::sameTorrent)
        return (downloading + playing).distinct()
    }

    private fun PlayableItem.fetchedAt(): PlayableItem {
        val original = item.mediaUrl ?: return this
        val rewritten = rewrites.apply(original.value)
        if (rewritten == original.value) return this
        val url = HttpUrl.parse(rewritten) ?: return this
        return copy(item = item.copy(mediaUrl = url))
    }

    private fun strategyFor(item: PlayableItem): DownloadStrategy {
        val torrent = item.item.isTorrent
        val atHome = item.fetchUrl?.value?.let(rewrites::covers) == true
        val client = if (torrent) torrentHttp else http
        val routes = videoAndPodcastDownloads(
            engine = engine,
            preferredAudioLanguages = { listOf("en") },
            resolver = resolverFor(decodersOf[item.item.id.value].orEmpty()),
            transferClient = if (atHome) client else client.outsideOnly(mayReach),
            sabr = SabrRoute.NONE,
            capToDeviceReach = false,
        )
        return if (torrent && atHome) ResetsTorrentsOnFailure(routes, torrServer::reset) else routes
    }

    private fun resolverFor(decoders: List<PhoneDecoder>): VideoResolver = resolvers.getOrPut(decoders) {
        val began = System.nanoTime()
        Diag.log("home", "a resolver for ${PhoneCodecs(decoders).screen}")
        VideoResolver(
            engine = engine,
            skipSegments = sponsorBlock,
            codecSupport = PhoneCodecs(decoders),
            playerStreams = InnerTubePlayerStreams(
                innerTube,
                account = SignedInTvPlayer(account, stamps, innerTube, nSolver, signatures),
                solveN = solvingChallenges(stamps, nSolver, signatures),
                embedded = embedded::player,
                preferAccount = { true },
                botBackOff = polite.botBackOff,
                live = LiveStreamManifest(LiveStreamManifest.headsOver(http), LocalManifests::publish),
            ),
            preferredAudioLanguages = { listOf("en") },
            lookupStore = lookups,
            streamStatus = streamStatus::of,
        ).also {
            Diag.log("home", "dewidebug that resolver was built in ${(System.nanoTime() - began) / NANOS_PER_MS}ms")
        }
    }

    fun warmUp() {
        PlayerWarmer(engine, stamps::playerScriptUrl).start(scope)
        scope.launch { resolverFor(emptyList()) }
    }

    suspend fun acceptHanded(request: TargetQueueRequest) {
        if (request.handed.isEmpty()) return
        val began = System.nanoTime()
        val kept = withTimeoutOrNull(HANDED_PROBE_MS) { handOver.accept(request.handed, streamStatus::of) } ?: 0
        Diag.log(
            "handover",
            "dewidebug ${request.handed.size} handed resolve(s) from ${request.from?.label}: $kept kept, " +
                "${(System.nanoTime() - began) / NANOS_PER_MS}ms",
        )
    }

    fun free(): Long = downloadDir.apply { mkdirs() }.usableSpace

    override suspend fun start(request: HomeJobRequest): Started {
        val item = request.item.toPlayable() ?: return Started.Refused("❌ That item can't be downloaded")
        holds.pointAtLibrary(item, request.audioOnly)?.let { return it }
        val id = item.item.id
        val again = if (request.byHand) holds.askedByHand(id, request.audioOnly) else JellyfinHolds.AskedAgain.AsEver
        if (again is JellyfinHolds.AskedAgain.Refused) return Started.Refused(again.why)
        if (again != JellyfinHolds.AskedAgain.AlreadyHere && free() < freeFloorBytes) {
            return Started.Refused("❌ Not enough space on the Pi (${sizeText(free() / GB, "GB")} free)")
        }
        if (again == JellyfinHolds.AskedAgain.Gone) holds.forgetRow(id)
        decodersOf[item.item.id.value] = request.decoders
        saveDecoders(decodersFile, decodersOf)
        Diag.log(
            "home",
            "job ${item.item.id.value} \"${item.item.title}\" audioOnly=${request.audioOnly} " +
                "maxHeight=${request.maxHeight} decoders=${request.decoders.size} free=${free() / GB}GB " +
                "byHand=${request.byHand}",
        )
        withDownloadOrigin(if (request.byHand) DownloadOrigin.HAND else DownloadOrigin.AUTOMATIC) {
            manager.download(item, request.audioOnly, request.maxHeight)
        }
        if (item.item.thumbnailUrl == null) scope.launch { posters.repair(manager.observeRecords().first()) }
        return Started.Accepted(item.item.id.value)
    }

    private val changes = JobChanges()

    private suspend fun readJobs(): List<HomeJob> {
        val records = holds.forgetGone(manager.observeRecords().first())
        val plans = manager.retryPlans().first()
        val facts = manager.facts().first()
        finished.keepOnly(records.mapNotNullTo(HashSet()) { (it.state as? DownloadState.Downloaded)?.localPath })
        return records.map { record ->
            val id = record.item.item.id
            val stateCame = (record.state as? DownloadState.Downloading)?.came
            val mergedFacts = facts[id]?.let { existing ->
                if (existing.came == null && stateCame != null) existing.copy(came = stateCame) else existing
            } ?: stateCame?.let { DownloadFacts(came = it) }
            record.toJob(plans[id], finished).copy(facts = mergedFacts?.kept())
        }
    }

    override suspend fun jobs(since: String?): HomeJobs {
        val part = changes.since(since) { readJobs() }
        val signedIn = account.isSignedIn()
        return HomeJobs(
            part.jobs,
            free(),
            signedIn,
            health?.problems(part.all, signedIn).orEmpty(),
            uploadLimit(),
            youTubeOwner = ownership.owner()?.label?.takeIf { signedIn },
            piVersion = BuildInfo.VERSION,
            listNumber = part.number,
            changesSince = part.changesSince,
            playlists = playlistsNumber(),
            gone = part.gone,
        )
    }

    private fun uploadLimit(): Long = (free() - freeFloorBytes).coerceIn(0L, MAX_UPLOAD_BYTES)

    private val uploads = UploadReceiver(manager, ::uploadLimit, ::free)

    override suspend fun receive(id: String, audioOnly: Boolean, declaredBytes: Long, body: InputStream): Received =
        uploads.receive(id, audioOnly, declaredBytes, body)

    override suspend fun cancel(id: String): Unit = manager.delete(MediaItemId(id))

    override suspend fun retry(id: String, oneOfMany: Boolean) {
        val item = MediaItemId(id)
        if (oneOfMany) manager.retryMany(listOf(item)) else manager.retry(item)
    }

    override suspend fun fileOf(id: String): File? = manager.observeDownloaded().first()
        .firstOrNull { it.playable.item.id.value == id }?.localPath?.let(::File)?.takeIf { it.isFile }

    val watchHistory: YouTubeWatchHistory = HttpYouTubeWatchHistory(account, http, innerTube, stamps)

    suspend fun signedInToYouTube(): Boolean = account.isSignedIn()

    fun youTubeOwnerId(): String? = ownership.owner()?.id

    fun transcriptLoader(): TranscriptLoader = TranscriptLoader(OkHttpTextFetcher(http))

    suspend fun captionsOf(item: PlayableItem): List<SubtitleTrack> {
        val resolved = resolverFor(emptyList()).resolve(item, "pre-summary")
        Diag.log(
            "digest",
            "${item.item.id.value}: ${resolved?.subtitles?.size ?: 0} caption track(s) found for an overnight summary" +
                if (resolved == null) " (the item did not resolve)" else "",
        )
        return resolved?.subtitles.orEmpty()
    }

    suspend fun skipsOf(item: PlayableItem, videoId: String, categories: Set<SkipCategory>): SegmentLookup {
        val id = item.item.id
        val copy = manager.observeDownloaded().first().firstOrNull { it.item.id == id }
        if (copy?.sponsorSegmentsCut == true) {
            Diag.log("sponsorblock", "${id.value}: not looking segments up, the copy at home had them cut out")
            return SegmentLookup.Answered(emptyList())
        }
        return sponsorBlock.lookup(videoId, categories)
    }

    fun forgetAddressOf(item: PlayableItem) {
        (item.handle as? PlayHandle.Video)?.let { resolverFor(emptyList()).forget(it.watchUrl) }
    }

    suspend fun castOf(item: PlayableItem, picture: Boolean): CastItem? {
        val id = item.item.id.value
        if (!picture || item.handle !is PlayHandle.Video || fileOf(id) != null) return null
        val resolved = resolverFor(emptyList()).resolve(item, "target-cast") ?: return null
        val pairs = resolved.qualities.filter { it.audioUrl != null }
        val chosen = pairs.firstOrNull()
        if (chosen == null) {
            Diag.log(
                "targets",
                "$id: no stream with its own audio to build a ladder from (${resolved.qualities.size} offered)"
            )
            return null
        }
        val rewrite = { url: String -> rewrites.apply(url) }
        val video = rewrite(chosen.videoUrl.value)
        val subtitles = TvSubtitles.from(resolved.subtitles)
        Diag.log(
            "targets",
            "$id: ${resolved.subtitles.size} caption track(s) found, ${subtitles.size} the TV can read " +
                "[${subtitles.joinToString { it.language ?: "?" }}]",
        )
        val wait = YoungStreamUrl.retryDelayMs(video, System.currentTimeMillis(), errorCount = 1)
        Diag.log(
            "targets",
            "$id: a picture for a TV, ${chosen.label} with its own audio, ladder of ${pairs.size}, " +
                "young wait ${wait ?: 0}ms",
        )
        wait?.let { delay(it) }
        return CastItem(
            mediaId = id,
            uri = video,
            separateAudioUrl = chosen.audioUrl?.value?.let(rewrite),
            listening = false,
            ladder = pairs.flatMap { it.frameRateRungs }.filter { it.audioUrl != null }
                .map { CastRung(rewrite(it.videoUrl.value), it.height, it.codec, it.fps) },
            durationMs = item.item.duration?.inWholeMilliseconds,
            subtitles = subtitles,
            picture = Picture.YES,
        )
    }

    /** An address the owner named, a file sent from a phone (ADR 215), or one that leads outside (ADR 110). */
    private suspend fun mayBeHandedOver(item: PlayableItem, url: String): Boolean = rewrites.covers(url) ||
        (item.item.isOnThisPhone && SharedAddress.isOne(url)) || http.staysOutside(url, mayReach)

    suspend fun soundOf(item: PlayableItem, picture: Boolean = false): String? {
        fileOf(item.item.id.value)?.let { file ->
            Diag.log("targets", "${item.item.id.value}: the copy at home, ${file.name}")
            return file.path
        }
        val url = when (val handle = item.handle) {
            is PlayHandle.Video -> resolverFor(emptyList()).resolve(item, if (picture) "target-picture" else "speaker")
                ?.let { if (picture) it.item.mediaUrl else it.audioOnlyUrl ?: it.item.mediaUrl }
            is PlayHandle.Podcast -> (handle.audioUrl ?: item.item.mediaUrl)?.takeIf { mayBeHandedOver(item, it.value) }
            is PlayHandle.LocalVideo, is PlayHandle.External, is PlayHandle.Karaoke -> null
        }?.value?.let(rewrites::apply)
        val wait = url?.let { YoungStreamUrl.retryDelayMs(it, System.currentTimeMillis(), errorCount = 1) }
        Diag.log(
            "targets",
            "${item.item.id.value}: ${item.handle.label} picture=$picture -> " +
                "${if (url == null) "no stream" else "a stream"}, young wait ${wait ?: 0}ms",
        )
        wait?.let { delay(it) }
        return url
    }

    override suspend fun signIn(handover: AccountHandover): Admission {
        val admission = ownership.admit(handover.from)
        if (admission is Admission.Refused) return admission
        tokens.save(
            OAuthTokens(
                AccessToken(handover.accessToken),
                RefreshToken(handover.refreshToken),
                handover.expiresAtEpochSeconds
            ),
        )
        Diag.log(
            "home",
            "${handover.from?.label} handed over its YouTube sign-in; signed in now: ${account.isSignedIn()}",
        )
        return admission
    }

    override suspend fun signOut(by: String?): Admission {
        if (!ownership.mayForget(by)) {
            val owner = ownership.owner()?.label ?: "another phone"
            return Admission.Refused("🔒 Only the phone that signed the home server in ($owner) can sign it out")
        }
        tokens.clear()
        ownership.clear()
        Diag.log("home", "YouTube sign-in forgotten at the request of ${by ?: "an unidentified phone"}")
        return Admission.Accepted
    }

    companion object {
        const val FREE_FLOOR_BYTES = 20L * 1_000_000_000L
        const val MAX_UPLOAD_BYTES = 64L * 1_000_000_000L
        private const val GB = 1_000_000_000L
        private const val READ_TIMEOUT_S = 60L
        private const val TORRENT_READ_TIMEOUT_S = 600L
    }
}

internal fun DownloadRecord.toJob(plan: RetryPlan?, finished: FinishedFiles = FinishedFiles()): HomeJob {
    val base = HomeJob(
        item.item.id.value,
        item.toBackup(),
        HomeJobState.WAITING,
        audioOnly = false,
        queuedAtEpochMs = queuedAt?.toEpochMilli(),
    )
    val state = state
    return when (state) {
        is DownloadState.Downloading -> {
            val phase = state.phase
            if (plan != null && phase is DownloadPhase.RetryingIn) {
                base.copy(
                    state = HomeJobState.WAITING,
                    bytes = state.downloadedBytes,
                    totalBytes = state.totalBytes,
                    error = phase.reason.takeIf { it.isNotBlank() },
                    retry = HomeRetry(plan.attempt, plan.of, plan.atMs),
                )
            } else {
                base.copy(
                    state = HomeJobState.DOWNLOADING,
                    bytes = state.downloadedBytes,
                    totalBytes = state.totalBytes,
                )
            }
        }
        is DownloadState.Downloaded -> {
            val file = finished.look(state.localPath)
            base.copy(
                state = HomeJobState.DONE,
                audioOnly = state.audioOnly,
                height = state.height,
                bytes = file.bytes,
                totalBytes = file.bytes,
                finishedAtEpochMs = downloadedAt?.toEpochMilli()
                    ?: modifiedAt(item.item.id.value, File(state.localPath)),
                fileKey = file.key,
            )
        }
        is DownloadState.Failed -> if (plan == null) {
            base.copy(state = HomeJobState.FAILED, error = state.reason)
        } else {
            base.copy(
                state = HomeJobState.WAITING,
                error = state.reason,
                retry = HomeRetry(plan.attempt, plan.of, plan.atMs),
            )
        }
        DownloadState.NotDownloaded -> base
    }
}

private val finishedFromFile = ConcurrentHashMap.newKeySet<String>()

private fun modifiedAt(id: String, file: File): Long? {
    val modified = file.lastModified().takeIf { it > 0 }
    if (finishedFromFile.add(id)) {
        val outcome = if (modified == null) {
            "its file ${file.name} cannot be seen, so none is sent"
        } else {
            "using its file's modification time $modified"
        }
        Diag.log("home", "dewidebug job $id has no recorded finish time; $outcome")
    }
    return modified
}

internal class Rewrites(private val pairs: List<Pair<String, String>>) {
    /** One of the home server's own addresses, by the owner's say-so (one may be named to stay as it is). */
    fun covers(url: String): Boolean = pairs.any { url.startsWith(it.first) }

    fun apply(url: String): String {
        val (from, to) = pairs.firstOrNull { url.startsWith(it.first) } ?: return url
        return to + url.removePrefix(from)
    }
}

internal fun rewritesFrom(spec: String?): Rewrites = Rewrites(
    spec.orEmpty().split(';').mapNotNull { pair ->
        pair.split('=', limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() }?.let { it[0] to it[1] }
    },
)

private val DECODERS = MapSerializer(String.serializer(), ListSerializer(PhoneDecoder.serializer()))

internal fun loadDecoders(file: File): Map<String, List<PhoneDecoder>> =
    runCatching { AskJson.decodeFromString(DECODERS, file.readText()) }.getOrDefault(emptyMap())

internal fun saveDecoders(file: File, all: Map<String, List<PhoneDecoder>>) {
    runCatching {
        file.writeTextReplacing(AskJson.encodeToString(DECODERS, all.toMap()))
    }
        .onFailure { Diag.warn("home", "decoders not saved", it) }
}

private const val NANOS_PER_MS = 1_000_000L
private const val HANDED_PROBE_MS = 3_000L
