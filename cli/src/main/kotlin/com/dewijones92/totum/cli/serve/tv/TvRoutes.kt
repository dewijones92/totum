package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.cli.serve.Routes
import com.dewijones92.totum.cli.serve.answer
import com.dewijones92.totum.cli.serve.reply
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import com.sun.net.httpserver.HttpExchange
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/**
 * What a Totum TV may ask of the Pi over the internet, and nothing else (ADR 332). The gate let it in with its own
 * token, and proved the id in the address; an id anywhere else counts for nothing.
 */
internal class TvRoutes(
    private val tvs: FarTvs,
    private val door: TvDoor,
    private val lookAt: (tv: String) -> Unit,
    private val serve: (HttpRequest) -> HttpReply,
) : Routes {
    private val refusals = AtomicLong()

    override fun handles(path: String): Boolean = path == TvAddress.START || path.startsWith("${TvAddress.START}/")

    override fun handle(exchange: HttpExchange, method: String, path: String) {
        val asked = TvAddress.read(exchange.requestURI.toString())
        val kind = when {
            asked is TvAddress.Screen && method == "POST" -> if (asked.call == "poll") POLL else OTHER
            asked is TvAddress.Stream && method in READS && tvs.isGiven(asked.tv, asked.session) -> STREAM
            else -> null
        }
        if (asked == null || kind == null) return refused(exchange, asked)
        when (val entry = door.enter(asked.tv, kind)) {
            is TvDoor.Entry.Refused -> exchange.reply(BUSY, """{"error":"⏳ too much at once"}""")
            is TvDoor.Entry.In -> try {
                exchange.answer(replyTo(asked, exchange, method))
            } catch (_: InterruptedException) {
                Diag.log(FarTvs.TAG, "dewidebug ${asked.tv}: a waiting $kind call was ended")
            } catch (e: IOException) {
                Diag.log(FarTvs.TAG, "dewidebug ${asked.tv}: a $kind call broke off: ${e.javaClass.simpleName}")
            } finally {
                entry.leave()
            }
        }
    }

    private fun replyTo(asked: TvAddress, exchange: HttpExchange, method: String): HttpReply = when (asked) {
        is TvAddress.Screen -> {
            val said = exchange.requestBody.readNBytes(MOST_SAID + 1)
            if (said.size > MOST_SAID) {
                Diag.warn(FarTvs.TAG, "dewidebug ${asked.tv} said over $MOST_SAID bytes with ${asked.call}; refused")
                HttpReply.Bytes(TOO_LARGE, "application/json", """{"error":"too long"}""".toByteArray())
            } else {
                val greets = asked.call == "hello"
                if (greets) lookAt(asked.tv)
                tvs.link.replyToGuest(asked.tv, asked.call, said.toString(Charsets.UTF_8), asked.tv)
                    .also { if (greets && tvs.markOf(asked.tv) == null) lookAt(asked.tv) }
            }
        }
        is TvAddress.Stream -> {
            val headers = exchange.requestHeaders.entries
                .associate { (name, values) -> name.lowercase() to values.first() }
            serve(HttpRequest(method, asked.path, headers, asked.tv))
        }
    }

    private fun refused(exchange: HttpExchange, asked: TvAddress?) {
        val count = refusals.incrementAndGet()
        if (count == 1L || count % LOG_EVERY == 0L) {
            val what = asked?.let { "${it.tv}, a ${it.javaClass.simpleName} call" } ?: "an address no TV has"
            Diag.warn(FarTvs.TAG, "dewidebug refused ${exchange.requestMethod} for $what (so far: $count)")
        }
        exchange.reply(NOT_FOUND, """{"error":"no such route"}""")
    }

    private companion object {
        val POLL = TvDoor.Kind.POLL
        val STREAM = TvDoor.Kind.STREAM
        val OTHER = TvDoor.Kind.OTHER
        val READS = setOf("GET", "HEAD")
        const val MOST_SAID = 64 * 1024
        const val NOT_FOUND = 404
        const val TOO_LARGE = 413
        const val BUSY = 503
        const val LOG_EVERY = 100L
    }
}
