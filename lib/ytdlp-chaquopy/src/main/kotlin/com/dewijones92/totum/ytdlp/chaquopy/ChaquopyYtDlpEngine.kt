package com.dewijones92.totum.ytdlp.chaquopy

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.ytdlp.ChannelResult
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import com.dewijones92.totum.ytdlp.EngineState
import com.dewijones92.totum.ytdlp.EngineVersions
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.FfmpegMerge
import com.dewijones92.totum.ytdlp.PlayerWarmth
import com.dewijones92.totum.ytdlp.VideoSearchResult
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.bridge.AUTO_CAPTION_LANGUAGES
import com.dewijones92.totum.ytdlp.bridge.parseChannel
import com.dewijones92.totum.ytdlp.bridge.parseDownloadCompletion
import com.dewijones92.totum.ytdlp.bridge.parseEngineState
import com.dewijones92.totum.ytdlp.bridge.parseExtraction
import com.dewijones92.totum.ytdlp.bridge.parsePlayerWarmth
import com.dewijones92.totum.ytdlp.bridge.parseSearch
import com.dewijones92.totum.ytdlp.bridge.parseSolvedN
import com.dewijones92.totum.ytdlp.bridge.parseVersions
import com.dewijones92.totum.ytdlp.rescue.RescuePolicy
import com.dewijones92.totum.ytdlp.rescue.StartDecision
import com.dewijones92.totum.ytdlp.rescue.YtDlpSolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The real [YtDlpEngine]: yt-dlp running on an embedded CPython runtime
 * (Chaquopy). All Python calls happen off the main thread on [dispatcher].
 */
public class ChaquopyYtDlpEngine(
    context: Context,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    updateCacheDir: File? = null,
    private val useV8: Boolean = true,
) : YtDlpEngine {

    private val appContext = context.applicationContext
    private val updateCache = updateCacheDir?.let { YtDlpUpdateCache(it) }

    private val python: Python by lazy {
        if (!Python.isStarted()) Python.start(AndroidPlatform(appContext))
        Python.getInstance()
    }

    private val bundled = bundledPairFromBuild()

    @Volatile
    private var rescueVersion: String? = null

    /** The downloaded rescue yt-dlp version this process is running instead of the bundled one, or null. */
    public val activeRescueVersion: String? get() = rescueVersion

    private val bridge by lazy {
        // The bundled yt-dlp runs unless a cached rescue passes RescuePolicy, and then it is put in
        // place BEFORE totum_ytdlp does `import yt_dlp`. A rescue that is not newer than the bundled
        // one, cannot get a solver library it accepts, or fails to import is dropped.
        activate(rescueToTry())
        python.getModule("totum_ytdlp").also { module ->
            runCatching { module.callAttr("configure_log_sink", bridgeLog) }
                .onFailure { Diag.warn("engine", "dewidebug the bridge could not be given its log sink", it) }
        }
    }

    private fun rescueToTry(): CachedUpdate? {
        val cache = updateCache
        val update = cache?.activeUpdate()
        val required = update?.let { runCatching { YtDlpSolver.requiredBy(it.wheel.readBytes()) }.getOrNull() }
        val decision = update?.let { RescuePolicy.atStart(bundled, it.candidate(), required) }
        val verdict = decision?.let { "${it::class.simpleName}: ${it.why}" } ?: "bundled"
        Diag.log(
            "engine",
            "dewidebug yt-dlp start: bundled=${bundled.ytDlp}/yt-dlp-ejs ${bundled.solver}, " +
                "cached rescue=${update?.version ?: "none"} (solver ${update?.solverVersion ?: "bundled"}, " +
                "needs ${required ?: "unknown"}, proven=${update?.let { cache?.isProven(it.version) }}), " +
                "rescue wanted=${cache?.rescueWanted() ?: "no"}; decision: $verdict",
        )
        if (cache != null && update != null && decision is StartDecision.Drop) {
            cache.discard(update)
            Diag.warn("engine", "dewidebug downloaded yt-dlp ${update.version} dropped, bundled ${bundled.ytDlp} runs")
        }
        return update.takeIf { decision is StartDecision.Try }
    }

    private fun activate(use: CachedUpdate?) {
        val answer = python.getModule("totum_bootstrap")
            .callAttr("activate", use?.wheel?.absolutePath, use?.solver?.absolutePath).toString()
        val activation = UpdateActivation.parse(answer)
        if (activation == null) {
            Diag.warn("engine", "dewidebug yt-dlp activation gave an unreadable answer, keeping the cache: $answer")
            return
        }
        if (use == null || activation.active) {
            Diag.log("engine", "dewidebug yt-dlp update: ${activation.describe(use)}")
            if (use != null) rescueVersion = use.version
        } else {
            Diag.warn("engine", "dewidebug yt-dlp update: ${activation.describe(use)}")
            updateCache?.reject(use)
        }
    }

    private val bridgeLog = object : BridgeLog {
        override fun log(line: String) = Diag.log("engine", line)
    }

    @Suppress("SpreadOperator")
    private val calls = FaultSafeBridge { function, args -> bridge.callAttr(function, *args)?.toString() }

    /** Directory yt-dlp is pointed at for ffmpeg; null if not bundled for this ABI. */
    private val ffmpegLocation: String? by lazy { FfmpegBinary.locationDir(appContext) }

    /**
     * Hands yt-dlp the bundled QuickJS once, rather than per call: the path never changes for
     * an install, and yt-dlp reads it out of its options on every extraction anyway.
     */
    private val jsRuntimeConfigured: Boolean by lazy {
        val path = QuickJsBinary.executablePath(appContext)
        bridge.callAttr("configure_js_runtime", path)
        Diag.log("engine", "JS runtime: ${path ?: "none bundled for this ABI — formats will be missing"}")
        Diag.log(
            "engine",
            bridge.callAttr("configure_caption_languages", AUTO_CAPTION_LANGUAGES.toTypedArray()).toString(),
        )
        if (useV8) {
            Diag.log("engine", bridge.callAttr("configure_v8_solver", v8.runtime).toString())
        } else {
            Diag.log("engine", "v8 solver off for this engine — QuickJS solves every challenge")
        }
        true
    }

    private val v8: V8Solver by lazy { V8Solver.get(appContext) }

    override suspend fun warmUp(): Unit = withContext(dispatcher) {
        timed("warm up") {
            check(jsRuntimeConfigured)
            Diag.log("engine", "warmed: ${calls.call("warm_up")}")
        }
    }

    override suspend fun warmPlayer(playerUrl: String): PlayerWarmth = withContext(dispatcher) {
        check(jsRuntimeConfigured)
        timed("warm player") { parsePlayerWarmth(calls.call("prepare_player", playerUrl)) }
    }

    override suspend fun engineState(): EngineState = withContext(dispatcher) {
        check(jsRuntimeConfigured)
        parseEngineState(calls.call("engine_state"))
    }

    override suspend fun versions(): EngineVersions = withContext(dispatcher) {
        parseVersions(calls.call("versions"))
    }

    override suspend fun extract(url: HttpUrl): ExtractionResult = withContext(dispatcher) {
        check(jsRuntimeConfigured)
        timed("extract ${url.value}") {
            parseExtraction(url, calls.call("extract", url.value))
        }
    }

    override suspend fun searchVideos(query: String, maxResults: Int): VideoSearchResult =
        withContext(dispatcher) {
            timed("search (${query.length} characters)") { parseSearch(calls.call("search", query, maxResults)) }
        }

    override suspend fun fetchChannel(url: HttpUrl, maxVideos: Int): ChannelResult =
        withContext(dispatcher) {
            timed("channel ${url.value}") {
                parseChannel(url, calls.call("channel", url.value, maxVideos))
            }
        }

    override suspend fun solveN(challenges: List<String>, playerUrl: String): Map<String, String> =
        withContext(dispatcher) {
            check(jsRuntimeConfigured)
            timed("solve ${challenges.size} n parameter(s)") {
                parseSolvedN(calls.call("solve_n", challenges.toTypedArray(), playerUrl))
            }
        }

    override suspend fun mergeStreams(video: File, audio: File, output: File): String? {
        val ffmpeg = ffmpegLocation?.let { File(it, "ffmpeg") } ?: return "ffmpeg is not bundled"
        return FfmpegMerge.merge(ffmpeg.absolutePath, video, audio, output)
    }

    override suspend fun solveSignatures(challenges: List<String>, playerUrl: String): Map<String, String> =
        withContext(dispatcher) {
            check(jsRuntimeConfigured)
            timed("solve ${challenges.size} signature(s)") {
                parseSolvedN(calls.call("solve_sig", challenges.toTypedArray(), playerUrl))
            }
        }

    /**
     * Times every trip into Python and records it: these are the app's slowest calls and
     * the ones a user is most likely to be waiting on. A Python-side error used to reach
     * the caller with no trace of where it came from.
     *
     * The catch is deliberately broad because Python's errors are not a Kotlin type we
     * can enumerate. Nothing is swallowed — every exception is rethrown unchanged.
     */
    @Suppress("TooGenericExceptionCaught")
    private inline fun <T> timed(what: String, block: () -> T): T {
        val startedAt = System.currentTimeMillis()
        return try {
            block().also {
                val took = System.currentTimeMillis() - startedAt
                Vitals.add("engine.callMs", took)
                Vitals.add("engine.calls")
                Diag.log("engine", "$what in ${took}ms")
            }
        } catch (e: CancellationException) {
            // Navigating away mid-search is not a failure and must not be counted as one.
            Diag.log("engine", "$what cancelled after ${System.currentTimeMillis() - startedAt}ms")
            throw e
        } catch (e: Exception) {
            Vitals.add("engine.failures")
            Diag.warn("engine", "$what threw after ${System.currentTimeMillis() - startedAt}ms", e)
            throw e
        }
    }

    override fun download(request: DownloadRequest): Flow<DownloadEvent> = channelFlow {
        check(jsRuntimeConfigured)
        trySend(DownloadEvent.Started(request.url))
        // yt-dlp calls the hook synchronously on the download thread. A plain
        // flow{} would reject emissions from there ("flow invariant violated"),
        // so the channel — safe to send to from any thread — carries them out.
        val listener = object : ProgressListener {
            override fun onProgress(downloadedBytes: Long, totalBytes: Long, etaSeconds: Long) {
                trySend(
                    DownloadEvent.Progress(
                        bytesDownloaded = downloadedBytes,
                        totalBytes = totalBytes.takeIf { it > 0 },
                        etaSeconds = etaSeconds,
                    ),
                )
            }
        }
        // Named because a download's extraction is invisible otherwise: yt-dlp does its own
        // extract_info inside the download, so a report showed two ~12s extractions per
        // queued play with nothing to say the second was the downloader's.
        Diag.log("download", "extracting for download: ${request.url.value.takeLast(ID_CHARS)}")
        val resultJson = calls.call(
            "download",
            request.url.value,
            request.targetDirectory.absolutePath,
            request.formatId,
            listener,
            ffmpegLocation,
            request.sponsorBlockCategories.joinToString(","),
        )
        trySend(parseDownloadCompletion(request.url, resultJson) { File(it) })
    }.buffer(Channel.UNLIMITED).flowOn(dispatcher)
}

/** Enough of a watch URL to recognise the video in a log line. */
private const val ID_CHARS = 11

/** Called from Python (yt-dlp progress hook) via Chaquopy's Java proxying. */
public interface ProgressListener {
    public fun onProgress(downloadedBytes: Long, totalBytes: Long, etaSeconds: Long)
}
