package com.dewijones92.totum.cli.serve

import com.sun.net.httpserver.HttpExchange
import java.net.URLDecoder

internal fun HttpExchange.reply(code: Int, body: String) {
    val bytes = body.toByteArray()
    responseHeaders.add("Content-Type", "application/json")
    sendResponseHeaders(code, bytes.size.toLong())
    responseBody.use { it.write(bytes) }
}

internal fun HttpExchange.queryAll(name: String): List<String> =
    requestURI.rawQuery.orEmpty().split('&').filter { it.startsWith("$name=") }
        .map { URLDecoder.decode(it.removePrefix("$name="), Charsets.UTF_8) }

internal fun HttpExchange.query(name: String): String? = queryAll(name).firstOrNull()

internal interface Routes {
    fun handles(path: String): Boolean
    fun handle(exchange: HttpExchange, method: String, path: String)
}
