package com.dewijones92.totum.data.digest

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
public data class PreSummaryCandidates(val items: List<BackupItem>)

@Serializable
public data class PreSummary(
    val itemId: String,
    val title: String,
    val digest: TranscriptDigest,
    val blocks: Int,
    val atEpochMs: Long,
)

@Serializable
public data class PreSummaryList(val summaries: List<PreSummary>, val candidates: Int = 0)

public object PreSummaryRules {
    public const val MAX_PER_NIGHT: Int = 3
    public const val MAX_LOOKS_PER_NIGHT: Int = 6
    public const val MAX_CANDIDATES: Int = 30
    public const val LONG_SECONDS: Int = 600
    public const val MAX_KEPT: Int = 100

    public fun isLong(item: BackupItem): Boolean = (item.durationMs ?: 0L) >= LONG_SECONDS * MS

    public fun candidatesFrom(items: List<BackupItem>): List<BackupItem> =
        items.filter(::isLong).distinctBy { it.itemId }.take(MAX_CANDIDATES)

    public fun pick(
        candidates: List<BackupItem>,
        alreadyDone: Set<String>,
        max: Int = MAX_PER_NIGHT,
        lookedAtMs: Map<String, Long> = emptyMap(),
    ): List<BackupItem> =
        candidates.filter { isLong(it) && it.itemId !in alreadyDone }
            .distinctBy { it.itemId }
            .sortedBy { lookedAtMs[it.itemId] ?: Long.MIN_VALUE }
            .take(max)

    public fun blocksAgree(keptBlocks: Int, blocksHere: Int): Boolean =
        kotlin.math.abs(keptBlocks - blocksHere) <= maxOf(MIN_SLACK, blocksHere * SLACK_PERCENT / PERCENT)

    private const val MS = 1000L
    private const val MIN_SLACK = 2
    private const val SLACK_PERCENT = 5
    private const val PERCENT = 100
}

public interface PreSummariesApi {
    public suspend fun send(candidates: PreSummaryCandidates): HomeAnswer<PreSummaryList>

    public suspend fun ready(): HomeAnswer<PreSummaryList>
}

public data class PreSummarySyncResult(val sent: Int, val ready: Int, val adopted: Int, val note: String)

public class PreSummarySync(
    private val api: () -> PreSummariesApi?,
    private val digests: DigestService,
    private val enabled: () -> Boolean,
    private val candidates: suspend () -> List<BackupItem>,
) {
    private var withdrawn = false

    public suspend fun sync(): PreSummarySyncResult {
        val home = api() ?: return skipped("no home server is set up")
        if (!enabled()) return withdraw(home)
        val wanted = PreSummaryRules.candidatesFrom(candidates())
        withdrawn = false
        return when (val answer = home.send(PreSummaryCandidates(wanted))) {
            is HomeAnswer.No -> skipped("the home server did not take the list: ${answer.reason}")
            is HomeAnswer.Ok -> {
                val adopted = answer.value.summaries.count(digests::adoptFromHome)
                val note = "sent ${wanted.size} candidate(s), " +
                    "the Pi holds ${answer.value.summaries.size} summary(ies), " +
                    "took $adopted new"
                Diag.log(TAG, "overnight summaries: $note")
                PreSummarySyncResult(wanted.size, answer.value.summaries.size, adopted, note)
            }
        }
    }

    private suspend fun withdraw(home: PreSummariesApi): PreSummarySyncResult {
        if (withdrawn) return skipped("switched off and already withdrawn")
        return when (val answer = home.send(PreSummaryCandidates(emptyList()))) {
            is HomeAnswer.Ok -> {
                withdrawn = true
                Diag.log(TAG, "overnight summaries are off: told the Pi to summarise nothing")
                PreSummarySyncResult(0, 0, 0, "withdrawn")
            }
            is HomeAnswer.No -> skipped("switched off, but the Pi could not be told: ${answer.reason}")
        }
    }

    private fun skipped(why: String): PreSummarySyncResult {
        Diag.log(TAG, "overnight summaries not synced: $why")
        return PreSummarySyncResult(0, 0, 0, why)
    }

    private companion object {
        const val TAG = "digest"
    }
}

public class PreSummariesClient(
    client: OkHttpClient,
    private val base: String,
    token: () -> String,
) : PreSummariesApi {
    private val pi = HomePiCall(client, token, "digest")

    override suspend fun send(candidates: PreSummaryCandidates): HomeAnswer<PreSummaryList> {
        val body = AskJson.encodeToString(PreSummaryCandidates.serializer(), candidates).toRequestBody(JSON)
        return pi.call(
            "PUT /digest/candidates",
            { Request.Builder().url("$base/digest/candidates").put(body) },
            PreSummaryList.serializer(),
        )
    }

    override suspend fun ready(): HomeAnswer<PreSummaryList> =
        pi.call("GET /digest/ready", { Request.Builder().url("$base/digest/ready").get() }, PreSummaryList.serializer())

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
