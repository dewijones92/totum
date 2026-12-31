package com.dewijones92.totum.data.ask

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.state.StateReceipt
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

public interface AskService {
    public suspend fun ask(request: AskRequest, progress: (elapsedMs: Long) -> Unit = {}): AskOutcome<AskAnswer>
    public suspend fun vet(request: VetRequest, progress: (elapsedMs: Long) -> Unit = {}): AskOutcome<VetAnswer>

    public suspend fun uploadState(id: String, packed: ByteArray): AskOutcome<StateReceipt> =
        AskOutcome.Failed("❌ This build cannot send your app's data", WhoseWords.Totums)
}

public const val JOB_LOST_MESSAGE: String = "⚠️ The home server restarted; ask again"

public sealed interface AskOutcome<out T> {
    public data class Answered<T>(val value: T, val elapsedMs: Long) : AskOutcome<T>

    /** [reason] is for the screen. A log says [forTheLog], because a reason can quote what an AI was asked. */
    public data class Failed(val reason: String, val whose: WhoseWords = WhoseWords.Others()) : AskOutcome<Nothing> {
        public val forTheLog: String get() = when (whose) {
            WhoseWords.Totums -> reason
            is WhoseWords.Others -> listOfNotNull(whose.after, "${reason.length} characters").joinToString()
        }

        override fun toString(): String = "Failed($forTheLog)"
    }
}

/** Who wrote the reason of an [AskOutcome.Failed]. Said where it is made; when nobody says it, it is [Others]. */
public sealed interface WhoseWords {
    /** Fixed words of Totum's own, which quote nothing. Never for a text with something of an answer in it. */
    public data object Totums : WhoseWords

    /** The home server's, an AI's or not known. [after] is what is safe to log of it: a state, an HTTP code. */
    public data class Others(val after: String? = null) : WhoseWords
}

internal val TOOK_TOO_LONG = AskOutcome.Failed("❌ The home server took too long", WhoseWords.Totums)
internal val JOB_LOST = AskOutcome.Failed(JOB_LOST_MESSAGE, WhoseWords.Totums)

internal fun HomeAnswer.No.failed(): AskOutcome.Failed =
    AskOutcome.Failed(reason, if (saysOwnWords) WhoseWords.Totums else WhoseWords.Others(httpCode?.let { "HTTP $it" }))

internal fun failedJob(state: JobState, error: String?): AskOutcome.Failed =
    if (error == null) {
        AskOutcome.Failed("❌ No answer", WhoseWords.Totums)
    } else {
        AskOutcome.Failed("❌ $error", WhoseWords.Others("job $state"))
    }

public class HttpAskService(
    private val client: OkHttpClient,
    private val base: String,
    private val token: () -> String,
    private val pollMs: Long = POLL_MS,
    private val giveUpMs: Long = GIVE_UP_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) : AskService {
    private val pi = HomePiCall(client, token, "ask", quotesAnswers = false)

    override suspend fun ask(request: AskRequest, progress: (Long) -> Unit): AskOutcome<AskAnswer> =
        run("ask", AskJson.encodeToString(AskRequest.serializer(), request), progress) { it.ask }

    override suspend fun vet(request: VetRequest, progress: (Long) -> Unit): AskOutcome<VetAnswer> =
        run("vet", AskJson.encodeToString(VetRequest.serializer(), request), progress) { it.vet }

    override suspend fun uploadState(id: String, packed: ByteArray): AskOutcome<StateReceipt> {
        val began = clock()
        val request = {
            Request.Builder().url("$base/ask-state?id=${URLEncoder.encode(id, Charsets.UTF_8)}")
                .header("Content-Encoding", "gzip")
                .put(packed.toRequestBody(OCTETS))
        }
        val what = "PUT /ask-state ($id, ${packed.size} bytes packed)"
        return when (val answer = pi.call(what, request, StateReceipt.serializer())) {
            is HomeAnswer.Ok -> {
                Diag.log("ask", "state $id uploaded: ${packed.size} bytes packed in ${clock() - began}ms")
                AskOutcome.Answered(answer.value, clock() - began)
            }
            is HomeAnswer.No -> answer.failed()
        }
    }

    private suspend fun <T> run(
        path: String,
        body: String,
        progress: (Long) -> Unit,
        answer: (AskJob) -> T?,
    ): AskOutcome<T> {
        val started = when (val answer = post(path, body)) {
            is HomeAnswer.Ok -> answer.value
            is HomeAnswer.No -> return answer.failed()
        }
        Diag.log("ask", "$path job ${started.id} started")
        var job = started
        val began = clock()
        while (job.state == JobState.RUNNING) {
            val waited = clock() - began
            if (waited >= giveUpMs) {
                Diag.warn("ask", "$path job ${job.id} still running after ${waited}ms; giving up")
                return TOOK_TOO_LONG
            }
            delay(pollMs)
            val polled = poll(job.id)
            if (polled is HomeAnswer.No && polled.httpCode == HTTP_NOT_FOUND) {
                Diag.warn(
                    "ask",
                    "$path job ${job.id}: the home server no longer knows it (HTTP 404), so it restarted " +
                        "and the job is lost",
                )
                return JOB_LOST
            }
            job = (polled as? HomeAnswer.Ok)?.value ?: job
            progress(job.elapsedMs)
        }
        val value = answer(job)
        return when {
            job.state == JobState.DONE && value != null -> AskOutcome.Answered(value, job.elapsedMs)
            else -> {
                failedJob(job.state, job.error).also { Diag.warn("ask", "$path job ${job.id}: ${it.forTheLog}") }
            }
        }
    }

    private suspend fun post(path: String, body: String): HomeAnswer<AskJob> = pi.call(
        "POST /$path",
        { Request.Builder().url("$base/$path").post(body.toRequestBody(JSON)) },
        AskJob.serializer(),
    )

    private suspend fun poll(id: String): HomeAnswer<AskJob> =
        pi.call("GET /job/$id", { Request.Builder().url("$base/job/$id").get() }, AskJob.serializer())

    private companion object {
        val JSON = "application/json".toMediaType()
        val OCTETS = "application/octet-stream".toMediaType()
        const val POLL_MS = 1_500L
        const val GIVE_UP_MS = 330_000L
        const val HTTP_NOT_FOUND = 404
    }
}
