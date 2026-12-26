package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.targets.DevicePlacesAsk
import com.dewijones92.totum.data.targets.PHONE_ID_HEADER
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

    public suspend fun queue(id: String, request: TargetQueueRequest, held: TargetState?): HomeAnswer<TargetState> =
        queue(id, request)

    public suspend fun control(id: String, control: TargetControl, held: TargetState?): HomeAnswer<TargetState> =
        control(id, control)

    public suspend fun plays(after: Long?): HomeAnswer<TargetPlaysAnswer> =
        HomeAnswer.No(HomePiCall.NEEDS_UPDATING, TargetsClient.NOT_FOUND)

    public suspend fun playsAndPlaces(after: Long?, places: DevicePlacesAsk?): HomeAnswer<TargetPlaysAnswer> =
        plays(after)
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
        val holding = holding(held)
        if (holding.isEmpty()) return targets()
        val url = "$base/targets?${holding.joinToString("&")}"
        val named = held.count { it.revision > 0 }
        return pi.call("GET /targets (holding $named revision(s))", { Request.Builder().url(url).get() }) {
            TargetsJson.decodeFromString(TargetsAnswer.serializer(), it)
        }
    }

    override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
        queue(id, request, held = null)

    override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
        control(id, control, held = null)

    override suspend fun queue(
        id: String,
        request: TargetQueueRequest,
        held: TargetState?,
    ): HomeAnswer<TargetState> = post(
        "POST /targets/queue?id=$id (${request.mode} ${request.items.size})",
        "targets/queue?id=${encoded(id)}",
        TargetQueueRequest.serializer(),
        request,
        held,
    )

    override suspend fun control(
        id: String,
        control: TargetControl,
        held: TargetState?,
    ): HomeAnswer<TargetState> = post(
        "POST /targets/control?id=$id (${control.action})",
        "targets/control?id=${encoded(id)}",
        TargetControl.serializer(),
        control,
        held,
    )

    override suspend fun plays(after: Long?): HomeAnswer<TargetPlaysAnswer> = playsAndPlaces(after, null)

    override suspend fun playsAndPlaces(after: Long?, places: DevicePlacesAsk?): HomeAnswer<TargetPlaysAnswer> {
        val asked = listOfNotNull(after?.let { "after=$it" }, places?.let { "places=${it.after}" })
        val query = if (asked.isEmpty()) "" else asked.joinToString("&", prefix = "?")
        val request = Request.Builder().url("$base/targets/plays$query").get()
        places?.let { request.header(PHONE_ID_HEADER, it.phoneId) }
        return pi.call("GET /targets/plays$query", { request }) {
            TargetsJson.decodeFromString(TargetPlaysAnswer.serializer(), it)
        }
    }

    private suspend fun <T> post(
        what: String,
        path: String,
        serializer: KSerializer<T>,
        body: T,
        held: TargetState?,
    ): HomeAnswer<TargetState> {
        val json = TargetsJson.encodeToString(serializer, body).toRequestBody(JSON)
        val holding = holding(listOfNotNull(held)).joinToString("") { "&$it" }
        return patient.call(what, { Request.Builder().url("$base/$path$holding").post(json) }) {
            TargetsJson.decodeFromString(TargetState.serializer(), it)
        }
    }

    private fun holding(held: List<TargetState>): List<String> =
        TargetRevisions.encodeHave(held).map { "have=${encoded(it)}" } +
            TargetRevisions.encodeMarks(held).map { "mark=${encoded(it)}" }

    private fun encoded(id: String) = URLEncoder.encode(id, Charsets.UTF_8).replace("+", "%20")

    public companion object {
        private val JSON = "application/json".toMediaType()
        private const val WAKE_PATIENCE_SECONDS = 60L
        public const val NOT_FOUND: Int = 404
    }
}
