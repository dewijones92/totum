package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.BuildInfo
import com.dewijones92.totum.cli.Command
import com.dewijones92.totum.cli.serve.ai.AiServer
import com.dewijones92.totum.cli.serve.ai.ClaudeCodeCompleter
import com.dewijones92.totum.cli.serve.ai.RemoteCompleter
import com.dewijones92.totum.cli.serve.ai.UsageLog
import com.dewijones92.totum.cli.serve.cast.BrowserScreens
import com.dewijones92.totum.cli.serve.cast.BrowserSource
import com.dewijones92.totum.cli.serve.cast.CastDeviceSource
import com.dewijones92.totum.cli.serve.cast.CastPlaces
import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.cast.PowerConfig
import com.dewijones92.totum.cli.serve.cast.castOutFromEnv
import com.dewijones92.totum.cli.serve.cast.doneWith
import com.dewijones92.totum.cli.serve.cast.knownCastsFrom
import com.dewijones92.totum.cli.serve.cast.knownDevicesFrom
import com.dewijones92.totum.cli.serve.cast.piMediaTools
import com.dewijones92.totum.cli.serve.cast.piStreamsFromEnv
import com.dewijones92.totum.cli.serve.filing.FileCheck
import com.dewijones92.totum.cli.serve.filing.Filing
import com.dewijones92.totum.cli.serve.filing.FolderLibrary
import com.dewijones92.totum.cli.serve.filing.Jellyfin
import com.dewijones92.totum.cli.serve.filing.LibraryFiler
import com.dewijones92.totum.cli.serve.filing.MkvRemux
import com.dewijones92.totum.cli.serve.filing.Shelf
import com.dewijones92.totum.cli.serve.filing.SidecarMaker
import com.dewijones92.totum.cli.serve.jellyfin.jellyfinClientsFrom
import com.dewijones92.totum.cli.serve.jellyfin.jellyfinSubtitleLookup
import com.dewijones92.totum.cli.serve.power.PhoneLooks
import com.dewijones92.totum.cli.serve.speakers.KeepAwakeSettings
import com.dewijones92.totum.cli.serve.speakers.speakersFromEnv
import com.dewijones92.totum.cli.serve.targets.DevicePlacesKeeper
import com.dewijones92.totum.cli.serve.targets.KaraokeSongs
import com.dewijones92.totum.cli.serve.targets.PlayJournalKeeper
import com.dewijones92.totum.cli.serve.targets.SoundFiles
import com.dewijones92.totum.cli.serve.targets.TargetDecks
import com.dewijones92.totum.cli.serve.targets.TargetRoutes
import com.dewijones92.totum.cli.serve.targets.TargetStreams
import com.dewijones92.totum.cli.serve.targets.YouTubeProgress
import com.dewijones92.totum.cli.serve.targets.withGuardedWork
import com.dewijones92.totum.cli.serve.tasks.aiCompleterFromEnv
import com.dewijones92.totum.cli.serve.tasks.aiTaskRoutesFrom
import com.dewijones92.totum.cli.serve.tv.FarTvSource
import com.dewijones92.totum.cli.serve.tv.FarTvs
import com.dewijones92.totum.cli.serve.tv.TvDoor
import com.dewijones92.totum.cli.serve.tv.farTvRoutes
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.AskAnswer
import com.dewijones92.totum.data.ask.AskJob
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.ask.AskRequest
import com.dewijones92.totum.data.ask.JobState
import com.dewijones92.totum.data.ask.VetAnswer
import com.dewijones92.totum.data.ask.VetRequest
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.torrent.Cinemeta
import com.dewijones92.totum.polite.Politeness
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal class AskServer(
    private val brain: Brain,
    private val scope: CoroutineScope,
    private val home: HomeRoutes? = null,
    private val more: List<Routes> = emptyList(),
    private val ask: suspend (AskRequest) -> AskAnswer = { brain.suggest(it) },
    private val youTube: Politeness? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    concurrent: Int = JobBoard.CONCURRENT,
) {
    private val board = JobBoard<AskJob>(scope, clock, concurrent)

    fun start(port: Int): HttpServer = HttpServer.create(InetSocketAddress(port), 0).apply {
        executor = Executors.newFixedThreadPool(THREADS)
        createContext("/") { exchange -> exchange.use { handle(it) } }
        start()
        Diag.log("serve", "listening on $port")
    }

    fun startLoopback(port: Int, routes: Routes): HttpServer = HttpServer.create(InetSocketAddress(port), 0).apply {
        executor = Executors.newFixedThreadPool(LOOPBACK_THREADS)
        createContext("/") { exchange -> exchange.use { handleLoopback(it, routes) } }
        start()
        Diag.log("serve", "loopback listener on $port: /health and the targets, nothing else")
    }

    internal fun handleLoopback(exchange: HttpExchange, routes: Routes) {
        val path = exchange.requestURI.path.trimEnd('/')
        val method = exchange.requestMethod
        when {
            method == "GET" && path == "/health" -> health(exchange)
            routes.handles(path) -> routes.handle(exchange, method, path)
            else -> {
                Diag.warn("serve", "loopback listener refused $method $path: it answers /health and the targets only")
                exchange.reply(NOT_FOUND, """{"error":"no such route: $method $path"}""")
            }
        }
    }

    private fun health(exchange: HttpExchange) {
        if (scope.isActive) return exchange.reply(OK, healthJson())
        Diag.warn("serve", "dewidebug /health fails: the scope every background job runs in has ended")
        val dead = buildJsonObject {
            put("ok", false)
            put("version", BuildInfo.VERSION)
            put("error", "the server's background work has stopped")
        }
        exchange.reply(UNAVAILABLE, dead.toString())
    }

    private fun healthJson(): String {
        val homeJobs = home?.let { runBlocking { it.jobs() } }
        return buildJsonObject {
            put("ok", true)
            put("version", BuildInfo.VERSION)
            put("jobs", board.size)
            youTube?.let { put("youTube", youTubeState(it)) }
            homeJobs?.let { h ->
                put("homeJobs", h.jobs.size)
                put("freeBytes", h.freeBytes)
                put("youTubeSignedIn", h.youTubeSignedIn)
                put("problems", AskJson.encodeToJsonElement(ListSerializer(HomeProblem.serializer()), h.problems))
            }
        }.toString()
    }

    private fun youTubeState(polite: Politeness): JsonObject {
        val slow = polite.gate.slowDown.value?.takeIf { it.untilMs > clock() }
        val bot = polite.botBackOff.until.value?.takeIf { it > clock() }
        return buildJsonObject {
            put("inFlight", polite.gate.inFlight)
            put("maxInFlight", polite.gate.maxInFlight)
            put("queued", polite.gate.queued)
            put("backedOff", slow != null || bot != null)
            put("slowDownUntilMs", slow?.untilMs)
            put("slowDownReason", slow?.reason)
            put("botBackOffUntilMs", bot)
        }
    }

    internal fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path.trimEnd('/')
        val method = exchange.requestMethod
        when {
            method == "GET" && path == "/health" -> health(exchange)
            method == "POST" && path == "/ask" -> start(exchange, "ask", AskRequest.serializer()) { ask(it) }
            method == "POST" && path == "/vet" -> start(exchange, "vet", VetRequest.serializer()) { brain.vet(it) }
            method == "GET" && path.startsWith("/job/") -> job(exchange, path.removePrefix("/job/"))
            home != null && home.handles(path) -> home.handle(exchange, method, path)
            else -> more.firstOrNull { it.handles(path) }?.handle(exchange, method, path)
                ?: exchange.reply(NOT_FOUND, """{"error":"no such route: $method $path"}""")
        }
    }

    private fun <T> start(
        exchange: HttpExchange,
        what: String,
        serializer: KSerializer<T>,
        work: suspend (T) -> Any,
    ) {
        val text = exchange.requestBody.bufferedReader().readText()
        val request = runCatching { AskJson.decodeFromString(serializer, text) }.getOrElse {
            Diag.warn("serve", "$what: unreadable request of ${text.length} characters: ${it.forTheLog()}")
            exchange.reply(BAD_REQUEST, """{"error":"unreadable request"}""")
            return
        }
        val id = newId()
        Diag.log("serve", "$what job $id started: ${text.length} characters in")
        board.start(
            id,
            AskJob(id, JobState.RUNNING),
            work = { started ->
                runCatching { work(request) }.fold(
                    onSuccess = { answer ->
                        AskJob(
                            id,
                            JobState.DONE,
                            clock() - started,
                            ask = answer as? AskAnswer,
                            vet = answer as? VetAnswer,
                        )
                    },
                    onFailure = {
                        Diag.warn("serve", "$what job $id failed: ${it.forTheLog()}")
                        AskJob(id, JobState.FAILED, clock() - started, error = it.message ?: "failed")
                    },
                )
            },
            onSettled = { done -> Diag.log("serve", "$what job $id ${done.state} in ${done.elapsedMs}ms") },
        )
        exchange.reply(ACCEPTED, AskJson.encodeToString(AskJob.serializer(), AskJob(id, JobState.RUNNING)))
    }

    private fun job(exchange: HttpExchange, id: String) {
        val job = board.find(id) ?: return exchange.reply(NOT_FOUND, """{"error":"no such job"}""")
        val snapshot = job.status.let {
            if (it.state == JobState.RUNNING) it.copy(elapsedMs = board.sinceStart(job)) else it
        }
        exchange.reply(OK, AskJson.encodeToString(AskJob.serializer(), snapshot))
    }

    private companion object {
        const val OK = 200
        const val ACCEPTED = 202
        const val BAD_REQUEST = 400
        const val NOT_FOUND = 404
        const val UNAVAILABLE = 503
        const val THREADS = 16 + TvDoor.MOST_THREADS
        const val LOOPBACK_THREADS = 4
    }
}

private inline fun HttpExchange.use(block: (HttpExchange) -> Unit) {
    try {
        block(this)
    } catch (e: java.io.IOException) {
        Diag.warn("serve", "request $requestMethod $requestURI failed", e)
    } finally {
        close()
    }
}

private fun keepAwakeFromEnv(): KeepAwakeSettings = KeepAwakeSettings.parse(
    System.getenv("TOTUM_SPEAKERS_KEEP_AWAKE"),
    System.getenv("TOTUM_SPEAKERS_KEEP_AWAKE_SIGNAL"),
)

private const val DEFAULT_CAST_PORT = 8771
private const val DEFAULT_LOOPBACK_PORT = 8772

private fun CoroutineScope.sweepEvery(states: AskStates) = launch {
    while (true) {
        delay(STATE_SWEEP_MS)
        states.prune()
    }
}

internal suspend fun serveAsk(port: Int, out: (String) -> Unit, polite: Politeness): Int = withGuardedWork("serve") {
    val brain = brainFromEnv()
    val jellyfin = jellyfinFromEnv()
    val downloadDir = File(System.getenv("TOTUM_DOWNLOADS") ?: "${System.getProperty("user.home")}/totum-downloads")
    val dataDir = File(System.getenv("TOTUM_DATA") ?: "${System.getProperty("user.home")}/.totum")
    val health = HomeHealth(
        HomeHealth.Probes(
            freeBytes = { downloadDir.apply { mkdirs() }.usableSpace },
            ai = aiStateProbe(),
            jellyfin = jellyfin?.let { j -> { withContext(Dispatchers.IO) { j.reachable() } } },
            youTube = polite,
            wentBack = PiWentBack(File(dataDir, PiWentBack.NOTE), BuildInfo.VERSION)::current,
        ),
    )
    val mediaTools = piMediaTools(File(dataDir, "cast"))
    val home = HomeDownloads(
        dataDir = dataDir,
        downloadDir = downloadDir,
        scope = this,
        rewrites = rewritesFrom(System.getenv("TOTUM_REWRITE")),
        filer = filerFromEnv(brain, jellyfin, problems = health.filing),
        health = health,
        polite = polite,
        posterFor = Cinemeta(OkHttpClient())::posterFor,
        mediaTools = mediaTools,
    ).also { it.warmUp() }
    val targetsDir = File(home.dataDir, "targets")
    val phones = PhoneLooks()
    val audioCacheDir = System.getenv("TOTUM_AUDIO_CACHE_DIR")?.let(::File) ?: File(dataDir, "audio-cache")
    val streams = piStreamsFromEnv(mediaTools, polite, DEFAULT_CAST_PORT, audioCacheDir, File(dataDir, "refused.json"))
    val keepAwake = keepAwakeFromEnv()
    val browsers = BrowserScreens()
    val browserPage = streams.serveScreens(browsers.link)
    val farTvs = FarTvs(File(targetsDir, "far-tvs.json"))
    val karaoke = KaraokeSongs(OkHttpClient())
    val targets = TargetDecks(
        targetsDir,
        this,
        targetStreamsFrom(home, jellyfin, polite, karaoke),
        listOf(
            speakersFromEnv(targetsDir, streams::forSpeaker, streams::doneWith, keepAwake),
            castDevicesFromEnv(streams, targetsDir, File(home.dataDir, "airplay"), phones),
            BrowserSource(browsers, streams),
            FarTvSource(farTvs, streams),
            jellyfinClientsFrom(jellyfin),
        ),
        YouTubeProgress(home.watchHistory, home::signedInToYouTube),
        ownerId = home::youTubeOwnerId,
        warmDecks = keepAwake.any,
        plays = PlayJournalKeeper.open(File(targetsDir, "plays.jsonl")),
        places = DevicePlacesKeeper.open(File(targetsDir, "places.jsonl")),
    )
    home.itemsPlayingOnTargets = { targets.itemsInUse() }
    val sharedPlaylists = SharedPlaylistsFile(File(home.dataDir, "playlists/shared.json"))
    home.playlistsNumber = sharedPlaylists::number
    targets.saveOnShutdown()
    browsers.onEvicted = { screenId -> targets.forget(BrowserSource.idOf(screenId)) }
    browsers.keepWatching(this, targets::sourcesChanged)
    val states = AskStates().also { sweepEvery(it) }
    val browserAddress = browserAddressOf(System.getenv("TOTUM_CAST_BASE")).takeIf { browserPage }
    val targetRoutes = TargetRoutes(targets, { browserAddress }, home::acceptHanded, karaoke)
    val completer = aiCompleterFromEnv()
    val routes = listOfNotNull(
        phones.hearing(targetRoutes),
        overnightDigestsFrom(home, completer),
        farTvRoutes(farTvs, targets, streams),
        PhoneInboxRoutes(PhoneInboxStore(File(home.dataDir, "phone-inbox/inbox.json"))),
        PlaylistRoutes(sharedPlaylists),
        DeviceRoutes(DeviceBookFile(File(home.dataDir, "devices/known.json"))),
        castOutFromEnv(this, streams, jellyfin, home::fileOf),
        jellyfinRoutesFrom(jellyfin),
        AskStateRoutes(states),
    ) + aiTaskRoutesFrom(this, completer)
    val server =
        AskServer(brain, this, HomeRoutes(home), routes, ask = RoutedAsk(brain, states)::answer, youTube = polite)
    server.start(port)
    server.startLoopback(System.getenv("TOTUM_LOOPBACK_PORT")?.toIntOrNull() ?: DEFAULT_LOOPBACK_PORT, targetRoutes)
    out("totum serve: listening on $port")
    awaitCancellation()
}

private fun targetStreamsFrom(
    home: HomeDownloads,
    jellyfin: Jellyfin?,
    polite: Politeness,
    karaoke: KaraokeSongs,
) = TargetStreams(
    home::soundOf,
    jellyfin?.let { j -> { id -> j.streamUrl(id) } },
    SoundFiles(File(System.getenv("TOTUM_SOUNDS") ?: "/sounds")),
    liveRefusedUntil = { polite.botBackOff.until.value?.takeIf { it > System.currentTimeMillis() } },
    jellyfinSubtitles = jellyfinSubtitleLookup(jellyfin),
    castFromHome = home::castOf,
    skipsFromHome = home::skipsOf,
    forgetAtHome = home::forgetAddressOf,
    karaoke = karaoke,
)

internal suspend fun fileCheck(command: Command.FileCheck, out: (String) -> Unit): Int {
    val paths = FileCheck.listing(File(command.listing))
    val brain = brainFromEnv()
    val check = FileCheck(paths) { request, library ->
        if (command.rulesOnly) Filing.byRules(request.name, library, request.from) else brain.file(request)
    }
    if (command.tries.isNotEmpty()) {
        command.tries.forEach { tried ->
            val name = tried.substringBefore('|')
            val from = tried.substringAfter('|', "").ifBlank { null }
            val plan = check.plan(name, from)
            out("$name (from ${from ?: "-"}) -> ${plan.getOrNull() ?: "failed: ${plan.exceptionOrNull()?.message}"}")
        }
        return 0
    }
    val samples = check.samples(command.samples, command.seed)
    val by = if (command.rulesOnly) "by rules" else "with ${System.getenv("TOTUM_ASK_MODEL") ?: "haiku"}"
    out("filing ${samples.size} sample(s) $by")
    val results = check.run(samples)
    val report = FileCheck.report(if (command.rulesOnly) "rules" else "brain", results)
    command.out?.let { File(it).writeText(report) }
    out(FileCheck.summary(if (command.rulesOnly) "rules" else "brain", results))
    return 0
}

internal fun jellyfinFromEnv(env: (String) -> String? = System::getenv): Jellyfin? {
    val url = env("TOTUM_JELLYFIN_URL") ?: return null
    val key = env("TOTUM_JELLYFIN_KEY") ?: return null
    return Jellyfin(
        OkHttpClient(),
        url,
        key,
        mapOf(
            Shelf.MOVIES to (env("TOTUM_JELLYFIN_MOVIES") ?: "/data/movies"),
            Shelf.SERIES to (env("TOTUM_JELLYFIN_SERIES") ?: "/data/tvshows"),
        ),
    )
}

internal fun filerFromEnv(
    brain: Brain,
    jellyfin: Jellyfin?,
    env: (String) -> String? = System::getenv,
    problems: FilingProblems? = null,
): LibraryFiler? {
    val movies = env("TOTUM_LIBRARY_MOVIES") ?: return null
    val series = env("TOTUM_LIBRARY_SERIES") ?: return null
    val told = if (jellyfin != null) "will be told" else "not configured"
    Diag.log("filing", "filing finished torrents into $movies and $series; Jellyfin $told")
    return LibraryFiler(
        FolderLibrary(mapOf(Shelf.MOVIES to File(movies), Shelf.SERIES to File(series))),
        jellyfin,
        brain::file,
        refused = { why -> brain.refused("file", why) },
        sidecars = SidecarMaker()::make,
        remux = MkvRemux()::fixIfNeeded,
        problems = problems,
    )
}

internal fun aiStateProbe(env: (String) -> String? = System::getenv): suspend () -> HomeHealth.AiState {
    val remote = env("TOTUM_AI_URL") ?: return { HomeHealth.AiState.LOCAL }
    val http = OkHttpClient.Builder().callTimeout(AI_HEALTH_TIMEOUT_S, TimeUnit.SECONDS).build()
    return {
        withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url(remote.trimEnd('/') + "/health").build()).execute().use { response ->
                    val signed = AskJson.parseToJsonElement(response.body.string()).jsonObject["signedIn"]
                        ?.jsonPrimitive?.booleanOrNull
                    when (signed) {
                        true -> HomeHealth.AiState.SIGNED_IN
                        false -> HomeHealth.AiState.NOT_SIGNED_IN
                        null -> HomeHealth.AiState.UNKNOWN
                    }
                }
            }.getOrElse { HomeHealth.AiState.UNREACHABLE }
        }
    }
}

internal fun brainFromEnv(env: (String) -> String? = System::getenv): Brain {
    val remote = env("TOTUM_AI_URL")
    Diag.log(
        "ask",
        if (remote != null) "thinking through the AI service at $remote" else "thinking with the local claude"
    )
    return if (remote != null) {
        PromptBrain(
            RemoteCompleter(remote, OkHttpClient.Builder().readTimeout(AI_READ_TIMEOUT_S, TimeUnit.SECONDS).build())
        )
    } else {
        claudeCodeBrain(claude = env("TOTUM_CLAUDE") ?: "claude", model = env("TOTUM_ASK_MODEL") ?: "haiku")
    }
}

internal suspend fun aiServe(port: Int, out: (String) -> Unit): Int {
    val model = System.getenv("TOTUM_AI_MODEL") ?: "haiku"
    val usage =
        UsageLog(File(System.getenv("TOTUM_DATA") ?: "${System.getProperty("user.home")}/.totum", "ai-usage.jsonl"))
    val completer = ClaudeCodeCompleter(System.getenv("TOTUM_CLAUDE") ?: "claude", model, record = usage::record)
    val token = !System.getenv("CLAUDE_CODE_OAUTH_TOKEN").isNullOrBlank()
    val stored = File(System.getProperty("user.home"), ".claude/.credentials.json").isFile
    if (!token && !stored) {
        Diag.warn(
            "ai",
            "no Claude sign-in configured (CLAUDE_CODE_OAUTH_TOKEN is empty); saying so on /health"
        )
    }
    AiServer(completer, usage, model, hasCredentials = token || stored).start(port)
    out("totum ai-serve: $model listening on $port")
    awaitCancellation()
}

private const val AI_READ_TIMEOUT_S = 330L
private const val STATE_SWEEP_MS = 60_000L

private fun castDevicesFromEnv(
    streams: PiStreams,
    targetsDir: File,
    airplayDir: File,
    phones: PhoneLooks,
) = CastDeviceSource(
    knownDevicesFrom(
        knownCastsFrom(System.getenv("TOTUM_CAST_TARGETS")),
        knownCastsFrom(System.getenv("TOTUM_AIRPLAY_TARGETS")),
        knownCastsFrom(System.getenv("TOTUM_DLNA_TARGETS")),
        System.getenv("TOTUM_CAST_PROTOCOL_FIRST"),
        kodi = knownCastsFrom(System.getenv("TOTUM_KODI_TARGETS")),
    ),
    streams,
    System.getenv("TOTUM_WAKE_BROADCAST").orEmpty().split(','),
    CastPlaces(
        targetsDir,
        airplayDir,
        kodiCredentials = System.getenv("TOTUM_KODI_CREDENTIALS")?.takeIf { it.isNotBlank() }?.let(::File),
        kodiDash = System.getenv("TOTUM_KODI_FORMAT").equals("auto", ignoreCase = true),
    ),
    PowerConfig.fromEnv(
        System::getenv,
        File(System.getenv("TOTUM_DATA") ?: "${System.getProperty("user.home")}/.totum"),
        phones,
    ),
)

internal fun browserAddressOf(castBase: String?): String? =
    castBase?.trim()?.takeIf { it.isNotEmpty() }?.removePrefix("http://")?.trimEnd('/')
private const val AI_HEALTH_TIMEOUT_S = 5L

internal fun sidecars(files: List<String>, out: (String) -> Unit): Int {
    val maker = SidecarMaker()
    files.map(::File).filter { it.isFile }.forEach { video ->
        val made = maker.make(video)
        out("${video.name}: ${made.joinToString { it.name }.ifEmpty { "no new sidecars" }}")
    }
    return 0
}
