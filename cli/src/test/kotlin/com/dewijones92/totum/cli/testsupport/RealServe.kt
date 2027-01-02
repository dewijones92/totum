package com.dewijones92.totum.cli.testsupport

import com.dewijones92.totum.common.testing.TestPorts
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.TimeUnit

/** `totum serve` as its own process, with folders of its own and no way to the outside. */
class RealServe(private val data: File) {
    val port: Int = TestPorts.free()
    private val http = HttpClient.newHttpClient()
    private val log = File(data, "serve.log")
    private var process = started()

    private fun started(): Process {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val home = File(data, "home").apply { mkdirs() }
        val process = ProcessBuilder(
            java,
            "-Duser.home=${home.path}",
            "-cp",
            System.getProperty("java.class.path"),
            "com.dewijones92.totum.cli.MainKt",
            "serve",
            "--port=$port",
        )
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(log))
            .apply {
                environment().keys.removeAll { it.startsWith("TOTUM_") }
                environment() += mapOf(
                    "HOME" to home.path,
                    "TOTUM_DATA" to File(data, "data").path,
                    "TOTUM_DOWNLOADS" to File(data, "downloads").path,
                    "TOTUM_CAST_PORT" to "${TestPorts.free()}",
                    "TOTUM_LOOPBACK_PORT" to "${TestPorts.free()}",
                    "TOTUM_PYTHON" to "false",
                    "TOTUM_CLAUDE" to "false",
                    "TOTUM_VERBOSE" to "1",
                )
            }
            .start()
        repeat(TRIES) {
            if (runCatching { health() }.getOrNull() == OK) return process
            check(process.isAlive) { "totum serve stopped: ${log()}" }
            Thread.sleep(TRY_AGAIN_MS)
        }
        process.destroyForcibly()
        error("totum serve did not start: ${log()}")
    }

    private fun health(): Int = http.send(
        HttpRequest.newBuilder(URI("http://localhost:$port/health")).build(),
        HttpResponse.BodyHandlers.discarding(),
    ).statusCode()

    fun log(): String = log.takeIf { it.isFile }?.readText().orEmpty()

    fun restart() {
        stop()
        process = started()
    }

    fun stop() {
        process.destroyForcibly().waitFor(STOP_S, TimeUnit.SECONDS)
    }

    private companion object {
        const val OK = 200
        const val TRIES = 300
        const val TRY_AGAIN_MS = 100L
        const val STOP_S = 10L
    }
}
