package com.dewijones92.totum.browser.app

import com.dewijones92.totum.common.Diag
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

internal class Doorstep {
    private val server: ServerSocket? = try {
        ServerSocket(0, MOST_WAITING, InetAddress.getByName(THIS_DEVICE))
    } catch (e: IOException) {
        Diag.warn("browser", "dewidebug there is no doorstep, so no page opens", e)
        null
    }

    val place: String? get() = server?.let { "$THIS_DEVICE:${it.localPort}" }

    val address: String get() = "http://$place/"

    init {
        server?.let { thread(name = "doorstep", isDaemon = true) { answerAll(it) } }
    }

    private fun answerAll(server: ServerSocket) {
        while (true) {
            val asks = try {
                server.accept()
            } catch (_: IOException) {
                continue
            }
            thread(name = "doorstep-answer", isDaemon = true) { answer(asks) }
        }
    }

    private fun answer(asks: Socket) = try {
        asks.use {
            it.soTimeout = PATIENCE_MS
            val asked = it.getInputStream().bufferedReader()
            generateSequence(asked::readLine).take(MOST_LINES).takeWhile(String::isNotEmpty).count()
            it.getOutputStream().write(BLANK_PAGE)
        }
    } catch (_: IOException) {
        Unit
    }

    private companion object {
        const val THIS_DEVICE = "127.0.0.1"
        const val MOST_WAITING = 50
        const val MOST_LINES = 200
        const val PATIENCE_MS = 5_000
        const val BODY = "<!doctype html>"
        val BLANK_PAGE = listOf(
            "HTTP/1.1 200 OK",
            "Content-Type: text/html; charset=utf-8",
            "Content-Length: ${BODY.length}",
            "Cache-Control: no-store",
            "Connection: close",
            "",
            BODY,
        ).joinToString("\r\n").toByteArray()
    }
}
