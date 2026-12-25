package com.dewijones92.totum.cli.serve.ai

import com.dewijones92.totum.cli.serve.BrainFailure
import com.dewijones92.totum.cli.serve.CallerRefused
import com.dewijones92.totum.cli.serve.NotSignedIn
import com.dewijones92.totum.data.ask.AskJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

internal class RemoteCompleter(private val base: String, private val http: OkHttpClient) : Completer {

    override suspend fun complete(completion: Completion): JsonObject = completeDetailed(completion).structured

    override suspend fun completeDetailed(completion: Completion): Completed = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(base.trimEnd('/') + "/complete")
            .post(AskJson.encodeToString(Completion.serializer(), completion).toRequestBody(JSON))
            .build()
        val (code, body) = try {
            http.newCall(request).execute().use { it.code to it.body.string() }
        } catch (failure: IOException) {
            throw BrainFailure("the AI service could not be reached: ${failure.message}", failure)
        }
        when (code) {
            OK -> runCatching { AskJson.decodeFromString(Completed.serializer(), body) }
                .getOrElse { throw BrainFailure("the AI service answered something unreadable") }
            NOT_SIGNED_IN -> throw NotSignedIn()
            FORBIDDEN -> throw CallerRefused(refusalIn(body))
            else -> throw BrainFailure(
                "the AI service said $code: ${body.take(QUOTED)}",
                logged = "the AI service said $code with ${body.length} characters; its own log says why",
            )
        }
    }

    override suspend fun report(problem: ProblemReport) {
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(base.trimEnd('/') + "/report")
                .post(AskJson.encodeToString(ProblemReport.serializer(), problem).toRequestBody(JSON))
                .build()
            runCatching { http.newCall(request).execute().close() }
        }
    }

    private fun refusalIn(body: String): String =
        runCatching { AskJson.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
            ?: "🚫 the AI service refused this caller (${body.length} characters)"

    internal companion object {
        const val OK = 200
        const val NOT_SIGNED_IN = 503
        const val FORBIDDEN = 403
        private const val QUOTED = 300
        private val JSON = "application/json".toMediaType()
    }
}
