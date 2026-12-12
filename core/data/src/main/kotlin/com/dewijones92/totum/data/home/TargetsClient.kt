package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetPlaysAnswer
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetRevisions
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.data.targets.TargetsJson
import kotlinx.serialization.KSerializer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

public interface TargetsApi {
    public suspend fun targets(): HomeAnswer<TargetsAnswer>

    public suspend fun targets(held: List<TargetState>): HomeAnswer<TargetsAnswer> = targets()

    public suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState>
    public suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState>

    public suspend fun plays(after: Long?): HomeAnswer<TargetPlaysAnswer> =
        HomeAnswer.No(HomePiCall.NEEDS_UPDATING, TargetsClient.NOT_FOUND)
}

public class TargetsClient(
    client: OkHttpClient,
    private val base: String,
    token: () -> String,
) : TargetsApi {
    private val pi = HomePiCall(client, token, "targets")
    private val patient = HomePiCall(
        client.newBuilder().readTimeout(WAKE_PATIENCE_SECONDS, TimeUnit.SECONDS).build(),
        token,
        "targets",
    )

    override suspend fun targets(): HomeAnswer<TargetsAnswer> =
        pi.call("GET /targets", { Request.Builder().url("$base/targets").get() }) {
            TargetsJson.decodeFromString(TargetsAnswer.serializer(), it)
        }

    override suspend fun targets(held: List<TargetState>): HomeAnswer<TargetsAnswer> {
        val have = TargetRevisions.encodeHave(held)
        if (have.isEmpty()) return targets()
        val query = have.joinToString("&") { "have=${URLEncoder.encode(it, Charsets.UTF_8)}" }
        val url = "$base/targets?$query"
        return pi.call("GET /targets (holding ${have.size} revision(s))", { Request.Builder().url(url).get() }) {
            TargetsJson.decodeFromString(TargetsAnswer.serializer(), it)
        }
    }

    override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> = post(
        "POST /targets/queue?id=$id (${request.mode} ${request.items.size})",
        "targets/queue?id=${encoded(id)}",
        TargetQueueRequest.serializer(),
        request,
    )

    override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> = post(
        "POST /targets/control?id=$id (${control.action})",
        "targets/control?id=${encoded(id)}",
        TargetControl.serializer(),
        control,
    )

    override suspend fun plays(after: Long?): HomeAnswer<TargetPlaysAnswer> {
        val query = after?.let { "?after=$it" }.orEmpty()
        return pi.call("GET /targets/plays$query", { Request.Builder().url("$base/targets/plays$query").get() }) {
            TargetsJson.decodeFromString(TargetPlaysAnswer.serializer(), it)
        }
    }

    private suspend fun <T> post(
        what: String,
        path: String,
        serializer: KSerializer<T>,
        body: T,
    ): HomeAnswer<TargetState> {
        val json = TargetsJson.encodeToString(serializer, body).toRequestBody(JSON)
        return patient.call(what, { Request.Builder().url("$base/$path").post(json) }) {
            TargetsJson.decodeFromString(TargetState.serializer(), it)
        }
    }

    private fun encoded(id: String) = URLEncoder.encode(id, Charsets.UTF_8).replace("+", "%20")

    public companion object {
        private val JSON = "application/json".toMediaType()
        private const val WAKE_PATIENCE_SECONDS = 60L
        public const val NOT_FOUND: Int = 404
    }
}
