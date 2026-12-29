package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.home.DeviceBook
import com.dewijones92.totum.data.home.DeviceBookClient
import com.dewijones92.totum.data.home.DeviceGone
import com.dewijones92.totum.data.home.DeviceTold
import com.dewijones92.totum.data.home.DevicesAsk
import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import java.io.File
import java.io.IOException

/** The one file what is known about the signed-in devices is kept in, for its owner's eyes alone (ADR 341). */
internal class DeviceBookFile(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    private var book = read()

    @Synchronized
    fun change(what: String, how: (DeviceBook, nowMs: Long) -> DeviceBook): DeviceBook {
        val next = how(book, clock())
        if (next !== book) {
            save(next)
            book = next
        }
        Diag.log(TAG, "dewidebug $what: ${book.devices.size} device(s) known")
        return book
    }

    private fun read(): DeviceBook {
        if (!file.isFile) return DeviceBook()
        return try {
            AskJson.decodeFromString(DeviceBook.serializer(), file.readText())
        } catch (failure: SerializationException) {
            begunAnew(failure)
        } catch (failure: IOException) {
            begunAnew(failure)
        }
    }

    private fun begunAnew(failure: Exception): DeviceBook {
        Diag.warn(TAG, "dewidebug what is known about the devices could not be read (${failure.javaClass.simpleName})")
        file.keepAsideUnreadable(TAG, "devices")
        return DeviceBook()
    }

    private fun save(next: DeviceBook) {
        file.parentFile?.mkdirs()
        file.writeTextReplacing(AskJson.encodeToString(DeviceBook.serializer(), next), ownerOnly = true)
    }

    private companion object {
        const val TAG = "devices"
    }
}

internal class DeviceRoutes(private val kept: DeviceBookFile) : Routes {
    override fun handles(path: String): Boolean = path in PATHS

    override fun handle(exchange: HttpExchange, method: String, path: String) {
        if (method != "POST") return exchange.reply(NOT_FOUND, """{"error":"no such route: $method $path"}""")
        val text = exchange.requestBody.use { it.readNBytes(MOST_BYTES) }.decodeToString()
        try {
            exchange.reply(OK, answerTo(path, text))
        } catch (failure: SerializationException) {
            Diag.warn("devices", "dewidebug $path could not be read (${failure.javaClass.simpleName})")
            exchange.reply(BAD_REQUEST, """{"error":"unreadable"}""")
        }
    }

    private fun answerTo(path: String, text: String): String {
        fun <T> read(serializer: KSerializer<T>): T = AskJson.decodeFromString(serializer, text)
        when (path) {
            DeviceBookClient.PATH -> {
                val signedIn = read(DevicesAsk.serializer()).signedIn
                val book = kept.change("asked about ${signedIn.size}") { now, at -> now.onlyOf(signedIn, at) }
                val asked = book.copy(devices = book.devices.filter { it.signIn in signedIn })
                return AskJson.encodeToString(DeviceBook.serializer(), asked)
            }
            DeviceBookClient.TELL -> {
                val told = read(DeviceTold.serializer())
                kept.change("${told.signIn} told about itself") { now, at -> now.hear(told, at) }
            }
            else -> {
                val gone = read(DeviceGone.serializer()).signIn
                kept.change("$gone is forgotten") { now, _ -> now.forget(gone) }
            }
        }
        return """{"ok":true}"""
    }

    private companion object {
        val PATHS = setOf(DeviceBookClient.PATH, DeviceBookClient.TELL, DeviceBookClient.FORGET)
        const val OK = 200
        const val BAD_REQUEST = 400
        const val NOT_FOUND = 404
        const val MOST_BYTES = 64 * 1024
    }
}
