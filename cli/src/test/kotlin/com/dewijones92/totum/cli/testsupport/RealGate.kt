package com.dewijones92.totum.cli.testsupport

import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.testing.TestPorts
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.util.concurrent.Executors

/** `totum-auth` itself, asked before each request as nginx does on the Pi, with one phone signed in. */
class RealGate(
    private val data: File,
    phoneToken: String,
    private val cutsOff: String = "",
    private val mostBytes: Int = Int.MAX_VALUE,
    private val behind: () -> Int,
) {
    private val authPort = TestPorts.free()
    private val http = HttpClient.newHttpClient()
    private val auth: Process
    private val workers = Executors.newCachedThreadPool()
    private val front: HttpServer
    val port: Int get() = front.address.port

    /** The most bytes one request came with, of those let through. */
    @Volatile
    var largest: Int = 0
        private set
    val auths: String = "http://localhost:$authPort"

    init {
        val hash = MessageDigest.getInstance("SHA-256").digest(phoneToken.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val now = System.currentTimeMillis() / MS_PER_S
        File(data, "devices.json")
            .writeText("""[{"id":"d1","name":"Phone","hash":"$hash","created":$now,"lastUsed":$now}]""")
        auth = ProcessBuilder("python3", File("../server/totum-auth/server.py").path)
            .redirectErrorStream(true).redirectOutput(File(data, "log.txt"))
            .apply { environment().putAll(mapOf("DATA" to data.path, "PORT" to "$authPort")) }
            .start()
        waitForIt()
        front = HttpServer.create(InetSocketAddress(0), 0).apply {
            executor = workers
            createContext("/", ::pass)
            start()
        }
    }

    private fun waitForIt() {
        repeat(TRIES) {
            if (runCatching { check(null, "/") }.isSuccess) return
            Thread.sleep(TRY_AGAIN_MS)
        }
        error("totum-auth did not start: ${File(data, "log.txt").readText()}")
    }

    private fun check(token: String?, uri: String): Int {
        val ask = HttpRequest.newBuilder(URI("$auths/check")).header("X-Original-URI", uri)
        token?.let { ask.header(HomeServerAuth.HEADER, it) }
        return http.send(ask.build(), HttpResponse.BodyHandlers.discarding()).statusCode()
    }

    private fun pass(exchange: HttpExchange) = exchange.use {
        val uri = it.requestURI.toString()
        val allowed = check(it.requestHeaders.getFirst(HomeServerAuth.HEADER), uri)
        if (allowed != ALLOWED) return@use it.sendResponseHeaders(allowed, NO_BODY)
        val sent = it.requestBody.readBytes()
        if (sent.size > mostBytes) return@use it.sendResponseHeaders(TOO_LARGE, NO_BODY)
        largest = maxOf(largest, sent.size)
        val pi = "http://localhost:${behind()}${uri.removePrefix(cutsOff)}"
        val isForTheGate = uri.startsWith("/auth/")
        val on = HttpRequest.newBuilder(URI(if (isForTheGate) "$auths$uri" else pi))
            .method(it.requestMethod, HttpRequest.BodyPublishers.ofByteArray(sent))
        PASSED_ON.forEach { name -> it.requestHeaders.getFirst(name)?.let { value -> on.header(name, value) } }
        // The gate closes each connection after its answer, and this client would send the POST into the closed one.
        val client = if (isForTheGate) HttpClient.newHttpClient() else http
        val answer = client.send(on.build(), HttpResponse.BodyHandlers.ofInputStream())
        val said = answer.headers().firstValueAsLong("Content-Length")
        val length = if (said.isPresent) said.asLong.takeIf { bytes -> bytes > 0 } ?: NO_BODY else IN_CHUNKS
        answer.headers().firstValue("Content-Type").ifPresent { type -> it.responseHeaders.add("Content-Type", type) }
        it.sendResponseHeaders(answer.statusCode(), length)
        answer.body().use { body -> if (length != NO_BODY) body.copyTo(it.responseBody) }
    }

    fun stop() {
        front.stop(0)
        workers.shutdownNow()
        auth.destroyForcibly().waitFor()
    }

    private companion object {
        val PASSED_ON = listOf(HomeServerAuth.HEADER, "Content-Type", "Range")
        const val ALLOWED = 204
        const val TOO_LARGE = 413
        const val NO_BODY = -1L
        const val IN_CHUNKS = 0L
        const val MS_PER_S = 1_000L
        const val TRIES = 100
        const val TRY_AGAIN_MS = 100L
    }
}

private fun HttpExchange.use(block: (HttpExchange) -> Unit) = try {
    block(this)
} finally {
    close()
}
