package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.data.network.await
import kotlinx.coroutines.delay
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.time.Duration
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

/**
 * Posts reports and states to the sink. A small body goes in one post; a big one, or one a single post could not carry,
 * goes in parts (ADR 263), and whole again to a sink that does not take parts.
 */
internal class ReportSink(
    private val client: OkHttpClient,
    private val endpoint: () -> String? = HomeServerAuth::reportEndpoint,
    private val budget: SendBudget = SendBudget.DEFAULT,
    private val now: () -> Long = System::currentTimeMillis,
    private val partSent: PartSentLog = PartSentLog(file = null),
    weakLink: () -> Boolean = { false },
    pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val patient: OkHttpClient by lazy {
        client.newBuilder().followRedirects(false).followSslRedirects(false).build()
    }
    private val pace = PartPace(PartSizer(weakLink), PartPacer(now), now, pause)

    @Volatile private var gzRefusedAtMs: Long? = null

    @Volatile private var partsRefusedAtMs: Long? = null

    suspend fun post(body: String, what: String): Boolean = postReport(body, what).accepted

    suspend fun postReport(body: String, what: String, key: String? = null, trip: Trip = Trip()): SinkReply {
        if (refusedLately(gzRefusedAtMs)) return sendPlain(body, what, key, trip)
        val names = listOfNotNull(key?.let { REPORT_KEY_HEADER to it }).toMap()
        val gz = deliver(Parcel(gzip(body), GZ_PATH, names, savedAs = key), what, trip)
        if (gz.takenByTheGzipPath()) {
            gzRefusedAtMs = null
            return gz
        }
        if (!gz.gzipPathIsMissing()) return gz
        gzRefusedAtMs = now()
        Diag.log(
            "diagnostics",
            "$what: the sink has no gzip path " +
                "(HTTP ${gz.code}, ${if (gz.accepted) "no report id in the reply" else "refused"}); " +
                "sending plain JSON instead and not trying the gzip path again for " +
                "${ASK_AGAIN_AFTER.toMinutes()} minutes",
        )
        return sendPlain(body, what, key, trip)
    }

    suspend fun postState(
        gzipped: ByteArray,
        what: String,
        reportId: String?,
        key: String? = null,
        age: String? = null,
        savedAs: String? = null,
        trip: Trip = Trip(),
    ): SinkReply {
        val names = listOfNotNull(
            reportId?.let { REPORT_ID_HEADER to it },
            key?.let { REPORT_KEY_HEADER to it },
            age?.let { STATE_AGE_HEADER to it },
        ).toMap()
        return deliver(Parcel(gzipped, STATE_PATH, names, savedAs), what, trip)
    }

    private suspend fun sendPlain(body: String, what: String, key: String?, trip: Trip): SinkReply {
        val names = listOfNotNull(key?.let { REPORT_KEY_HEADER to it }).toMap()
        return whole(body.toRequestBody(JSON), "", names, what, trip)
    }

    /** A gzipped body on its way to one path. [savedAs] is the name its progress is remembered under, if it is. */
    private class Parcel(
        val bytes: ByteArray,
        val path: String,
        val names: Map<String, String>,
        val savedAs: String?,
    )

    private suspend fun deliver(parcel: Parcel, what: String, trip: Trip): SinkReply {
        pace.sizer.beginUpload()
        val size = parcel.bytes.size
        val resuming = parcel.savedAs?.let(partSent::of) != null
        if (refusedLately(partsRefusedAtMs)) return whole(parcel, what, trip)
        if (!resuming && size <= pace.sizer.size) {
            val upTo = if (size > ONE_POST_BYTES) PART_LIMIT else null
            val reply = whole(parcel, what, trip, upTo)
            if (reply.accepted) pace.sizer.took(size, reply.tookMs)
            if (reply.code != null || size <= ONE_POST_BYTES || !trip.online()) return reply
            pace.sizer.failed(size)
            Diag.log("diagnostics", "$what: one post of $size bytes got no reply, so it goes in parts from here")
        }
        return inParts(parcel, what, trip, resuming)
    }

    private suspend fun inParts(parcel: Parcel, what: String, trip: Trip, resuming: Boolean): SinkReply {
        if (address(parcel.path, what) == null) return SinkReply.NOT_POSTED
        val total = parcel.bytes.size
        val identity = sha256(parcel.bytes)
        val upload = PartUpload(
            what = what,
            total = total,
            trip = trip,
            pace = pace,
            onHave = { have -> if (have > 0) parcel.savedAs?.let { partSent.note(it, have, total.toLong()) } },
        ) { slice ->
            val body = parcel.bytes.toRequestBody(GZIP, slice.offset, slice.length)
            val marks = mapOf(PART_HEADER to "${slice.offset}/$total", PART_SHA_HEADER to identity)
            val allowed = minOf(budget.forBytes(slice.length.toLong()), PART_LIMIT, trip.left())
            exchange(body, parcel.path, parcel.names + marks, allowed, what, quiet = true)
        }
        val result = upload.run(resuming)
        return when (val end = result.end) {
            is PartsEnd.Answered -> {
                if (end.reply.accepted) finished(parcel, what, result)
                end.reply.copy(moved = result.moved)
            }
            is PartsEnd.Stopped -> end.reply.copy(moved = result.moved)
            is PartsEnd.NotTaken -> {
                partsRefusedAtMs = now()
                parcel.savedAs?.let(partSent::forget)
                Diag.log(
                    "diagnostics",
                    "$what: parts are not taken (${end.why}); sending it whole and not trying parts again for " +
                        "${ASK_AGAIN_AFTER.toMinutes()} minutes",
                )
                whole(parcel, what, trip)
            }
        }
    }

    private fun finished(parcel: Parcel, what: String, result: PartsResult) {
        val total = parcel.bytes.size.toLong()
        parcel.savedAs?.let { partSent.note(it, total, total) }
        if (result.resumedFrom == 0L) return
        FirstUses.note(
            FirstUses.Feature.UPLOAD_RESUMED,
            "$what of $total bytes, ${result.resumedFrom} already at the sink",
            "it went on from there and was accepted",
        )
    }

    private fun refusedLately(atMs: Long?): Boolean = atMs != null && now() - atMs < ASK_AGAIN_AFTER.toMillis()

    /** [upTo] cuts a try short that parts can take over from. */
    private suspend fun whole(parcel: Parcel, what: String, trip: Trip, upTo: Duration? = null): SinkReply =
        whole(parcel.bytes.toRequestBody(GZIP), parcel.path, parcel.names, what, trip, upTo)

    private suspend fun whole(
        body: RequestBody,
        path: String,
        names: Map<String, String>,
        what: String,
        trip: Trip,
        upTo: Duration? = null,
    ): SinkReply {
        pace.pacer.started()
        val began = now()
        val full = minOf(budget.forBytes(body.contentLength().coerceAtLeast(0)), trip.left())
        val allowed = if (upTo == null) full else minOf(full, upTo)
        return exchange(body, path, names, allowed, what, quiet = false).reply.copy(tookMs = now() - began)
    }

    private fun Trip.left(): Duration = Duration.ofMillis(leftMs().coerceAtLeast(LEAST_ALLOWED_MS))

    private class Address(val url: HttpUrl, val auth: Map<String, String>)

    private fun address(path: String, what: String): Address? {
        val url = endpoint()?.let { it + path }?.toHttpUrlOrNull()
        if (url == null) {
            Diag.log("diagnostics", "$what not posted: no home server is set up, so there is no sink to post to")
            return null
        }
        val auth = HomeServerAuth.headersFor(url.host)
        if (auth.isEmpty()) {
            Diag.log(
                "diagnostics",
                "$what not posted: ${url.host} is not the configured home server's sink, or this phone has no token",
            )
            return null
        }
        return Address(url, auth)
    }

    @Suppress("LongParameterList")
    private suspend fun exchange(
        body: RequestBody,
        path: String,
        names: Map<String, String>,
        allowed: Duration,
        what: String,
        quiet: Boolean,
    ): SinkAnswer {
        val address = address(path, what) ?: return SinkAnswer(SinkReply.NOT_POSTED)
        val host = address.url.host
        val bytes = body.contentLength().coerceAtLeast(0)
        val request = Request.Builder().url(address.url)
            .apply { (address.auth + names).forEach { (name, value) -> header(name, value) } }
            .post(body)
            .build()
        val started = now()
        return try {
            callFor(allowed).newCall(request).await().use { response ->
                if (!quiet) {
                    Diag.log(
                        "diagnostics",
                        "$what -> $host$path HTTP ${response.code} (${body.contentType()}, $bytes bytes, " +
                            "${now() - started} ms of ${allowed.seconds} s allowed)",
                    )
                }
                SinkAnswer(
                    SinkReply(response.code, response.peekBody(MAX_REPLY_BYTES).string()),
                    part = response.header(PART_REPLY_HEADER),
                    retryAfter = response.header("Retry-After"),
                )
            }
        } catch (e: IOException) {
            Diag.warn(
                "diagnostics",
                "$what post to $host$path failed after ${now() - started} ms of ${allowed.seconds} s allowed " +
                    "($bytes bytes)",
                e,
            )
            SinkAnswer(SinkReply.NOT_POSTED)
        }
    }

    private fun callFor(allowed: Duration): OkHttpClient = patient.newBuilder()
        .callTimeout(allowed.toMillis(), TimeUnit.MILLISECONDS)
        .readTimeout(allowed.toMillis(), TimeUnit.MILLISECONDS)
        .writeTimeout(allowed.toMillis(), TimeUnit.MILLISECONDS)
        .connectTimeout(minOf(allowed, CONNECT_LIMIT).toMillis(), TimeUnit.MILLISECONDS)
        .build()

    companion object {
        const val REPORT_ID_HEADER = "X-Totum-Report-Id"
        const val REPORT_KEY_HEADER = "X-Totum-Report-Key"
        const val STATE_AGE_HEADER = "X-Totum-State-Age"
        const val PART_HEADER = "X-Totum-Part"
        const val PART_SHA_HEADER = "X-Totum-Part-Sha256"
        const val PART_REPLY_HEADER = "X-Totum-Part-Reply"
        const val ONE_POST_BYTES = PartSizer.MIN
        private val JSON = "application/json".toMediaType()
        private val GZIP = "application/gzip".toMediaType()
        private const val STATE_PATH = "/state"
        private const val GZ_PATH = "/gz"
        private const val MAX_REPLY_BYTES = 512L
        private const val LEAST_ALLOWED_MS = 1_000L
        private val ASK_AGAIN_AFTER: Duration = Duration.ofHours(1)
        private val CONNECT_LIMIT: Duration = Duration.ofSeconds(20)
        private val PART_LIMIT: Duration = Duration.ofSeconds(60)
    }
}

private fun gzip(text: String): ByteArray {
    val out = ByteArrayOutputStream()
    GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
    return out.toByteArray()
}

private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(Locale.ROOT, it) }

internal data class SinkReply(
    val code: Int?,
    val body: String?,
    val moved: Boolean = false,
    val tookMs: Long = 0,
) {
    val accepted: Boolean get() = code != null && code in HTTP_OK_RANGE

    val retryable: Boolean
        get() = code == null || code >= HTTP_SERVER_ERROR ||
            code == HTTP_REQUEST_TIMEOUT || code == HTTP_TOO_MANY_REQUESTS

    val refusesThisReport: Boolean
        get() = code != null && code in HTTP_CLIENT_ERROR && code !in NOT_ABOUT_THE_REPORT

    fun reportId(): String? = body?.let { REPORT_ID_IN_REPLY.find(it)?.groupValues?.get(1) }

    /** A PC screen's address is answered in its own words, kept or refused, and never gets a report id. */
    private fun answersAScreenAddress(): Boolean = body != null && SCREEN_IN_REPLY.containsMatchIn(body)

    fun takenByTheGzipPath(): Boolean = accepted && (reportId() != null || answersAScreenAddress())

    fun gzipPathIsMissing(): Boolean =
        !answersAScreenAddress() && ((accepted && reportId() == null) || code in NO_GZIP_PATH)

    companion object {
        val NOT_POSTED = SinkReply(null, null)
        private val HTTP_OK_RANGE = 200..299
        private val HTTP_CLIENT_ERROR = 400..499
        private val NOT_ABOUT_THE_REPORT = setOf(401, 403, 404, 405, 408, 429)
        private const val HTTP_SERVER_ERROR = 500
        private const val HTTP_REQUEST_TIMEOUT = 408
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private val NO_GZIP_PATH = setOf(300, 301, 302, 303, 307, 308, 400, 403, 404, 405, 415, 501)
        private val REPORT_ID_IN_REPLY = Regex("\"id\"\\s*:\\s*\"(\\d{8}T\\d{6}-[0-9a-f]{8})\"")
        private val SCREEN_IN_REPLY = Regex("\"screen\"\\s*:\\s*\"(?:kept|refused)\"")
    }
}
