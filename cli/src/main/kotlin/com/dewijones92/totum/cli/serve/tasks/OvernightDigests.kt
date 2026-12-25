package com.dewijones92.totum.cli.serve.tasks

import com.dewijones92.totum.cli.serve.Routes
import com.dewijones92.totum.cli.serve.ai.CallerTools
import com.dewijones92.totum.cli.serve.reply
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.digest.PreSummary
import com.dewijones92.totum.data.digest.PreSummaryCandidates
import com.dewijones92.totum.data.digest.PreSummaryList
import com.dewijones92.totum.data.digest.PreSummaryRules
import com.dewijones92.totum.data.digest.TranscriptDigest
import com.dewijones92.totum.data.digest.TranscriptDigestRequest
import com.dewijones92.totum.data.digest.TranscriptText
import com.dewijones92.totum.data.transcript.Cue
import com.dewijones92.totum.data.transcript.TranscriptLoader
import com.dewijones92.totum.data.transcript.TranscriptResult
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.showKey
import com.sun.net.httpserver.HttpExchange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Serializable
internal data class NightLedger(
    val night: String = "",
    val done: List<String> = emptyList(),
    val tried: List<String> = emptyList(),
    val withoutTranscript: Map<String, Long> = emptyMap(),
)

@Suppress("TooManyFunctions")
internal class OvernightDigests(
    private val dir: File,
    private val runner: AiTaskRunner,
    private val transcripts: TranscriptLoader,
    private val captionsOf: suspend (PlayableItem) -> List<SubtitleTrack>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val windowStartHour: Int = DEFAULT_START_HOUR,
    private val windowEndHour: Int = DEFAULT_END_HOUR,
) : Routes {
    private val candidatesFile = File(dir, "candidates.json")
    private val readyFile = File(dir, "ready.json")
    private val ledgerFile = File(dir, "night.json")

    override fun handles(path: String): Boolean = path == CANDIDATES || path == READY || path == NOW

    override fun handle(exchange: HttpExchange, method: String, path: String) {
        when {
            method == "PUT" && path == CANDIDATES -> putCandidates(exchange)
            method == "GET" && path == READY -> exchange.reply(OK, readyJson())
            method == "POST" && path == NOW -> {
                val made = runBlocking { tonight(ignoreWindow = true) }
                Diag.log(TAG, "run by hand outside the window: $made summary(ies) made")
                exchange.reply(OK, readyJson())
            }
            else -> exchange.reply(NOT_FOUND, """{"error":"no such route: $method $path"}""")
        }
    }

    private fun putCandidates(exchange: HttpExchange) {
        val body = exchange.requestBody.bufferedReader().readText()
        val sent = runCatching { AskJson.decodeFromString(PreSummaryCandidates.serializer(), body) }.getOrNull()
            ?: return exchange.reply(BAD_REQUEST, """{"error":"unreadable candidates"}""")
        val kept = PreSummaryRules.candidatesFrom(sent.items)
        saveCandidates(kept)
        Diag.log(
            TAG,
            "candidates set by the phone: ${sent.items.size} sent, ${kept.size} kept " +
                "(${sent.items.size - kept.size} dropped as short or repeated); " +
                if (kept.isEmpty()) "nothing will be summarised overnight" else "tonight's turn comes from these",
        )
        exchange.reply(OK, readyJson())
    }

    fun candidates(): List<BackupItem> = runCatching {
        if (candidatesFile.exists()) {
            AskJson.decodeFromString(ListSerializer(BackupItem.serializer()), candidatesFile.readText())
        } else {
            emptyList()
        }
    }.getOrElse {
        Diag.warn(TAG, "the candidate list could not be read, treating it as empty: $it")
        emptyList()
    }

    fun ready(): List<PreSummary> = runCatching {
        if (readyFile.exists()) {
            AskJson.decodeFromString(ListSerializer(PreSummary.serializer()), readyFile.readText())
        } else {
            emptyList()
        }
    }.getOrElse {
        Diag.warn(TAG, "the ready summaries could not be read, treating them as none: $it")
        emptyList()
    }

    private fun readyJson(): String =
        AskJson.encodeToString(PreSummaryList.serializer(), PreSummaryList(ready(), candidates().size))

    private fun saveCandidates(items: List<BackupItem>) {
        dir.mkdirs()
        candidatesFile.writeTextReplacing(AskJson.encodeToString(ListSerializer(BackupItem.serializer()), items))
    }

    private fun saveReady(items: List<PreSummary>) {
        dir.mkdirs()
        readyFile.writeTextReplacing(AskJson.encodeToString(ListSerializer(PreSummary.serializer()), items))
    }

    private fun ledger(night: String): NightLedger = runCatching {
        if (ledgerFile.exists()) AskJson.decodeFromString(NightLedger.serializer(), ledgerFile.readText()) else null
    }.getOrNull().let { held ->
        when {
            held == null -> NightLedger(night)
            held.night == night -> held
            else -> NightLedger(night, withoutTranscript = held.withoutTranscript)
        }
    }

    private fun saveLedger(ledger: NightLedger) {
        dir.mkdirs()
        ledgerFile.writeTextReplacing(AskJson.encodeToString(NightLedger.serializer(), ledger))
    }

    fun inWindow(nowMs: Long = clock()): Boolean {
        val hour = Instant.ofEpochMilli(nowMs).atZone(zone).hour
        return hour in windowStartHour until windowEndHour
    }

    fun start(scope: CoroutineScope) {
        Diag.log(
            TAG,
            "overnight summaries watch the clock every ${CHECK_EVERY_MS / MS_PER_MINUTE} min; window " +
                "$windowStartHour:00 to $windowEndHour:00 ($zone), at most ${PreSummaryRules.MAX_PER_NIGHT} a night",
        )
        scope.launch {
            while (true) {
                runCatching { tonight() }.onFailure { Diag.warn(TAG, "tonight's pass failed: $it", it) }
                delay(CHECK_EVERY_MS)
            }
        }
    }

    suspend fun tonight(ignoreWindow: Boolean = false): Int {
        val now = clock()
        if (!ignoreWindow && !inWindow(now)) {
            Diag.log(TAG, "not summarising: ${Instant.ofEpochMilli(now).atZone(zone).hour}:00 is outside the window")
            return 0
        }
        val night = LocalDate.ofInstant(Instant.ofEpochMilli(now), zone).toString()
        var ledger = ledger(night)
        val done = ready().map { it.itemId }.toSet()
        val wanted = PreSummaryRules.MAX_PER_NIGHT - ledger.done.size
        val looks = PreSummaryRules.MAX_LOOKS_PER_NIGHT - ledger.tried.size
        if (wanted <= 0 || looks <= 0) {
            Diag.log(
                TAG,
                "night $night: done for the night (${ledger.done.size} summarised, ${ledger.tried.size} tried)",
            )
            return 0
        }
        val pool = candidates()
        val ids = pool.mapTo(mutableSetOf()) { it.itemId }
        ledger = ledger.copy(withoutTranscript = ledger.withoutTranscript.filterKeys { it in ids })
        val next = PreSummaryRules.pick(pool, done + ledger.tried, wanted, ledger.withoutTranscript).take(looks)
        Diag.log(
            TAG,
            "night $night: ${pool.size} candidate(s), ${done.size} already summarised, ${ledger.tried.size} tried " +
                "tonight, ${ledger.withoutTranscript.size} gave no transcript at their last look (there was none, or " +
                "it could not be fetched) and go last; " +
                "will try ${next.size} (room for $wanted, $looks look(s))",
        )
        var made = 0
        for (item in next) {
            ledger = ledger.copy(
                tried = ledger.tried + item.itemId,
                withoutTranscript = ledger.withoutTranscript + (item.itemId to clock()),
            )
            saveLedger(ledger)
            val cues = cuesOf(item) ?: continue
            ledger = ledger.copy(withoutTranscript = ledger.withoutTranscript - item.itemId)
            saveLedger(ledger)
            if (summarise(item, cues)) {
                made++
                ledger = ledger.copy(done = ledger.done + item.itemId)
                saveLedger(ledger)
            }
        }
        return made
    }

    private suspend fun cuesOf(item: BackupItem): List<Cue>? {
        val playable = item.toPlayable()
            ?: return null.also { Diag.warn(TAG, "${item.itemId}: skipped, its handle cannot be rebuilt") }
        return when (val loaded = transcriptOf(playable)) {
            is TranscriptResult.Loaded -> loaded.cues
            is TranscriptResult.None -> null.also { Diag.log(TAG, "${item.itemId}: skipped, ${loaded.why}") }
            is TranscriptResult.Failed -> null.also { Diag.warn(TAG, "${item.itemId}: skipped, ${loaded.why}") }
        }
    }

    private suspend fun summarise(item: BackupItem, cues: List<Cue>): Boolean {
        val blocks = TranscriptText.blocks(cues)
        val seconds = ((item.durationMs ?: cues.lastOrNull()?.endMs ?: 0L) / MS).toInt()
        val request = TranscriptDigestRequest(item.title, item.author.orEmpty(), seconds, TranscriptText.render(blocks))
        Diag.log(TAG, "${item.itemId}: summarising \"${item.title}\" (${seconds}s, ${blocks.size} blocks) overnight")
        val digest: TranscriptDigest = runCatching {
            val raw = runner.run(
                TranscriptPrompts.digestPrompt(request, CallerTools.PRESUMMARY, "tldr-and-chapters-overnight"),
                TranscriptDigest.serializer(),
            )
            TranscriptPrompts.enforcedDigest(request, raw)
        }.getOrElse {
            Diag.warn(TAG, "${item.itemId}: the model did not give a usable summary: $it")
            return false
        }
        val kept = ready().filterNot { it.itemId == item.itemId } +
            PreSummary(item.itemId, item.title, digest, blocks.size, clock())
        saveReady(kept.takeLast(PreSummaryRules.MAX_KEPT))
        Diag.log(TAG, "${item.itemId}: summary kept (${digest.tldr.size} line(s), ${digest.chapters.size} chapter(s))")
        return true
    }

    private suspend fun transcriptOf(playable: PlayableItem): TranscriptResult {
        val id = playable.item.id.value
        return when (playable.pillar) {
            MediaKind.VIDEO -> transcripts.forVideo(id, captionsOf(playable), LANGUAGE)
            MediaKind.PODCAST -> playable.item.showKey()?.value?.let(HttpUrl::parse)
                ?.let { transcripts.forEpisode(id, it) }
                ?: TranscriptResult.None("the episode names no feed")
        }
    }

    companion object {
        const val CANDIDATES = "/digest/candidates"
        const val READY = "/digest/ready"
        const val NOW = "/digest/now"
        const val DEFAULT_START_HOUR = 2
        const val DEFAULT_END_HOUR = 6
        const val CHECK_EVERY_MS = 15 * 60_000L
        private const val MS_PER_MINUTE = 60_000L
        private const val MS = 1000L
        private const val LANGUAGE = "en"
        private const val TAG = "digest"
        private const val OK = 200
        private const val BAD_REQUEST = 400
        private const val NOT_FOUND = 404
    }
}
