package com.dewijones92.totum.browser

import com.dewijones92.totum.common.Diag
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

public class Doorstep(private val open: () -> ServerSocket = { onThisDeviceOnly() }) {
    private val helpers =
        ThreadPoolExecutor(MOST_AT_ONCE, MOST_AT_ONCE, IDLE_S, TimeUnit.SECONDS, ArrayBlockingQueue(MOST_WAITING))
            .apply { allowCoreThreadTimeOut(true) }

    public var place: String? = null
        private set

    public val address: String get() = "http://$place/"

    public fun isAt(url: String?): Boolean = url != null && place != null && url.startsWith(address)

    public fun numberIn(url: String?): Int? =
        url?.takeIf(::isAt)?.removePrefix(address)?.takeIf { it.all { digit -> digit in '0'..'9' } }?.toIntOrNull()

    public fun stand(): String? {
        if (place != null) return place
        val server = try {
            open()
        } catch (e: IOException) {
            BrowserLog.happened(Happened.DOORSTEP_FAILED)
            Diag.warn("browser", "dewidebug there is no doorstep, so no page opens", e)
            return null
        }
        place = "$THIS_DEVICE:${server.localPort}"
        thread(name = "doorstep", isDaemon = true) { answerAll(server) }
        return place
    }

    private fun answerAll(server: ServerSocket) {
        while (!server.isClosed) {
            try {
                handOver(server.accept())
            } catch (_: IOException) {
                BrowserLog.happened(Happened.DOORSTEP_FAILED)
                Thread.sleep(PAUSE_MS)
            }
        }
    }

    private fun handOver(asks: Socket) = try {
        helpers.execute { answer(asks) }
    } catch (_: RejectedExecutionException) {
        asks.close()
    }

    private fun answer(asks: Socket) = try {
        asks.use {
            it.soTimeout = PATIENCE_MS
            if (it.getInputStream().read(ByteArray(MOST_BYTES)) > 0) it.getOutputStream().write(BLANK_PAGE)
        }
    } catch (_: IOException) {
        BrowserLog.happened(Happened.DOORSTEP_LEFT)
    }

    public companion object {
        public const val MOST_AT_ONCE: Int = 8
        private const val THIS_DEVICE = "127.0.0.1"
        private const val MOST_WAITING = 32
        private const val MOST_BYTES = 16_384
        private const val PATIENCE_MS = 1_000
        private const val PAUSE_MS = 500L
        private const val IDLE_S = 10L
        private const val BODY = "<!doctype html>"
        private val BLANK_PAGE = listOf(
            "HTTP/1.1 200 OK",
            "Content-Type: text/html; charset=utf-8",
            "Content-Length: ${BODY.length}",
            "Cache-Control: no-store",
            "Referrer-Policy: no-referrer",
            "Connection: close",
            "",
            BODY,
        ).joinToString("\r\n").toByteArray()

        private fun onThisDeviceOnly() = ServerSocket(0, MOST_WAITING, InetAddress.getByName(THIS_DEVICE))
    }
}
