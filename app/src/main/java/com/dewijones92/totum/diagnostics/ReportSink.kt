package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

internal class ReportSink(
    private val client: OkHttpClient,
    private val endpoint: () -> String? = HomeServerAuth::reportEndpoint,
    private val budget: SendBudget = SendBudget.DEFAULT,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val patient: OkHttpClient by lazy {
        client.newBuilder().followRedirects(false).followSslRedirects(false).build()
    }
    private var gzRefusedAtMs: Long? = null

    fun post(body: String, what: String): Boolean = postReport(body, what).accepted

    fun postReport(body: String, what: String, key: String? = null): SinkReply {
        if (gzipPathIsKnownMissing()) return sendPlain(body, what, key)
        val gz = send(gzip(body), what, GZ_PATH, reportId = null, key = key)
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
                "${GZ_RETRY_AFTER.toMinutes()} minutes",
        )
        return sendPlain(body, what, key)
    }

    fun postState(
        gzipped: ByteArray,
        what: String,
        reportId: String?,
        key: String? = null,
        age: String? = null,
    ): SinkReply = send(gzipped.toRequestBody(GZIP), what, STATE_PATH, reportId, key, age)

    private fun sendPlain(body: String, what: String, key: String?): SinkReply =
        send(body.toRequestBody(JSON), what, "", reportId = null, key = key)

    private fun gzipPathIsKnownMissing(): Boolean {
        val refused = gzRefusedAtMs ?: return false
        return now() - refused < GZ_RETRY_AFTER.toMillis()
    }

    private fun gzip(text: String): RequestBody {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return out.toByteArray().toRequestBody(GZIP)
    }

    private fun send(
        body: RequestBody,
        what: String,
        path: String,
        reportId: String?,
        key: String?,
        age: String? = null,
    ): SinkReply {
        val url = endpoint()?.let { it + path }?.toHttpUrlOrNull()
        if (url == null) {
            Diag.log("diagnostics", "$what not posted: no home server is set up, so there is no sink to post to")
            return SinkReply.NOT_POSTED
        }
        val headers = HomeServerAuth.headersFor(url.host)
        if (headers.isEmpty()) {
            Diag.log(
                "diagnostics",
                "$what not posted: ${url.host} is not the configured home server's sink, or this phone has no token",
            )
            return SinkReply.NOT_POSTED
        }
        val bytes = body.contentLength().coerceAtLeast(0)
        val allowed = budget.forBytes(bytes)
        val request = Request.Builder().url(url)
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .apply { reportId?.let { header(REPORT_ID_HEADER, it) } }
            .apply { key?.let { header(REPORT_KEY_HEADER, it) } }
            .apply { age?.let { header(STATE_AGE_HEADER, it) } }
            .post(body)
            .build()
        val started = now()
        return try {
            callFor(allowed).newCall(request).execute().use { response ->
                Diag.log(
                    "diagnostics",
                    "$what -> ${url.host}$path HTTP ${response.code} (${body.contentType()}, $bytes bytes, " +
                        "${now() - started} ms of ${allowed.seconds} s allowed)",
                )
                SinkReply(response.code, response.peekBody(MAX_REPLY_BYTES).string())
            }
        } catch (e: IOException) {
            Diag.warn(
                "diagnostics",
                "$what post to ${url.host}$path failed after ${now() - started} ms of ${allowed.seconds} s allowed " +
                    "($bytes bytes)",
                e,
            )
            SinkReply.NOT_POSTED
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
        private val JSON = "application/json".toMediaType()
        private val GZIP = "application/gzip".toMediaType()
        private const val STATE_PATH = "/state"
        private const val GZ_PATH = "/gz"
        private const val MAX_REPLY_BYTES = 512L
        private val GZ_RETRY_AFTER: Duration = Duration.ofHours(1)
        private val CONNECT_LIMIT: Duration = Duration.ofSeconds(20)
    }
}

internal data class SinkReply(val code: Int?, val body: String?) {
    val accepted: Boolean get() = code != null && code in HTTP_OK_RANGE

    val retryable: Boolean
        get() = code == null || code >= HTTP_SERVER_ERROR ||
            code == HTTP_REQUEST_TIMEOUT || code == HTTP_TOO_MANY_REQUESTS

    val refusesThisReport: Boolean
        get() = code != null && code in HTTP_CLIENT_ERROR && code !in NOT_ABOUT_THE_REPORT

    fun reportId(): String? = body?.let { REPORT_ID_IN_REPLY.find(it)?.groupValues?.get(1) }

    fun takenByTheGzipPath(): Boolean = accepted && reportId() != null

    fun gzipPathIsMissing(): Boolean = (accepted && reportId() == null) || code in NO_GZIP_PATH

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
    }
}
