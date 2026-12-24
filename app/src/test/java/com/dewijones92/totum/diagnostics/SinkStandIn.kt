package com.dewijones92.totum.diagnostics

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Behaves like the crash sink (`tools/crashlog-server`) behind the Pi's nginx: the same part protocol, the same
 * replies, and one rate limit for all three paths, 10 requests a minute with a burst of 20 for reports and 5 for
 * states, turned away with a bare 503.
 */
internal class SinkStandIn(private val clock: TestClock) : Dispatcher() {
    class Seen(val path: String, val bytes: Int, val part: String?, val report: String?)

    var takesParts = true
    var limited = true
    var signedOut = false
    var turnAwayNext = 0
    var spoilNext = 0

    val seen = mutableListOf<Seen>()
    var turnedAway = 0
        private set
    val reports = linkedMapOf<String, String>()
    val states = linkedMapOf<String, List<Byte>>()
    private val held = mutableMapOf<String, ByteArray>()
    private val answered = mutableMapOf<String, Answer>()
    private val finishedStates = mutableMapOf<String, ByteArray>()
    private var excess = 0.0
    private var lastAtMs: Long? = null

    private class Answer(val code: Int, val body: String)

    @Synchronized
    fun forget() {
        states.clear()
        reports.clear()
        held.clear()
        answered.clear()
        finishedStates.clear()
    }

    @Synchronized
    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        val body = request.body?.toByteArray() ?: ByteArray(0)
        val part = request.headers[ReportSink.PART_HEADER]
        val target = request.headers[ReportSink.REPORT_ID_HEADER] ?: request.headers[ReportSink.REPORT_KEY_HEADER]
        seen += Seen(path, body.size, part, target)
        if (turnedAwayByNginx(path)) return reply(Answer(503, ""))
        if (signedOut) return reply(Answer(401, ""))
        if (part == null || !takesParts) return reply(whole(path, body, target))
        return part(path, body, part, requireNotNull(request.headers[ReportSink.PART_SHA_HEADER]), target)
    }

    /** nginx's own sum: the excess falls at the rate, each request adds one, and over the burst is a refusal. */
    private fun turnedAwayByNginx(path: String): Boolean {
        if (turnAwayNext > 0) {
            turnAwayNext--
            return true
        }
        if (!limited) return false
        val at = clock.now()
        val next = lastAtMs?.let { (excess - (at - it) * PER_MINUTE / MS_PER_MINUTE + 1).coerceAtLeast(0.0) } ?: 0.0
        val burst = if (path == STATE) STATE_BURST else REPORT_BURST
        if (next > burst) {
            turnedAway++
            return true
        }
        excess = next
        lastAtMs = at
        return false
    }

    private fun part(path: String, body: ByteArray, place: String, sha: String, target: String?): MockResponse {
        val (offset, total) = place.split('/').map { it.toInt() }
        val name = "$path $sha $total"
        answered["$name $target"]?.let { return reply(it, FINAL) }
        finishedStates[name]?.let { return finish(path, name, it, target) }
        val have = held[name] ?: ByteArray(0)
        if (offset > have.size || offset + body.size > total) return soFar(have.size, code = 409)
        val now = if (offset + body.size > have.size) have + body.copyOfRange(have.size - offset, body.size) else have
        held[name] = now
        if (now.size < total) return soFar(now.size)
        held.remove(name)
        if (spoilNext > 0) {
            spoilNext--
            now[total / 2] = (now[total / 2] + 1).toByte()
        }
        if (shaOf(now) != sha) return soFar(0, code = 409)
        return finish(path, name, now, target)
    }

    private fun finish(path: String, name: String, body: ByteArray, target: String?): MockResponse {
        val answer = whole(path, body, target)
        answered["$name $target"] = answer
        if (path == STATE) finishedStates[name] = body
        return reply(answer, FINAL)
    }

    private fun whole(path: String, body: ByteArray, target: String?): Answer {
        val name = target ?: "nobody"
        if (path == PLAIN) return stored(name, body.decodeToString())
        val unpacked = unzip(body) ?: return Answer(400, """{"refused":"the gzip stream is cut short"}""")
        if (path != STATE) return stored(name, unpacked.decodeToString())
        val duplicate = states.putIfAbsent(name, body.toList()) != null
        return Answer(if (duplicate) 200 else 202, """{"state":"$name"}""")
    }

    private fun stored(key: String, report: String): Answer {
        val duplicate = reports.putIfAbsent(key, report) != null
        val id = "20261224T120000-%08x".format(reports.keys.indexOf(key))
        return Answer(if (duplicate) 200 else 202, """{"id":"$id"}""")
    }

    private fun soFar(have: Int, code: Int = 200) = reply(Answer(code, """{"have":$have}"""), "have=$have")

    private fun reply(answer: Answer, part: String? = null): MockResponse = MockResponse.Builder()
        .code(answer.code)
        .apply { if (part != null) addHeader(ReportSink.PART_REPLY_HEADER, part) }
        .body(answer.body)
        .build()

    companion object {
        const val STATE = "/ingest/state"
        const val REPORT = "/ingest/gz"
        const val PLAIN = "/ingest"
        private const val FINAL = "final"
        private const val PER_MINUTE = 10.0
        private const val MS_PER_MINUTE = 60_000
        private const val STATE_BURST = 5.0
        private const val REPORT_BURST = 20.0

        fun shaOf(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        private fun unzip(body: ByteArray): ByteArray? = try {
            GZIPInputStream(ByteArrayInputStream(body)).use { it.readBytes() }
        } catch (_: IOException) {
            null
        }
    }
}
