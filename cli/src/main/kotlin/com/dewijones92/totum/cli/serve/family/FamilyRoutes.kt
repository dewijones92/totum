package com.dewijones92.totum.cli.serve.family

import com.dewijones92.totum.cli.serve.Routes
import com.dewijones92.totum.cli.serve.reply
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.family.FamilyAnswer
import com.dewijones92.totum.data.family.FamilyAsk
import com.dewijones92.totum.data.family.FamilyHeard
import com.dewijones92.totum.data.family.FamilyListen
import com.dewijones92.totum.data.family.FamilyLook
import com.dewijones92.totum.data.family.FamilyOk
import com.dewijones92.totum.data.family.FamilyPassed
import com.dewijones92.totum.data.family.FamilySights
import com.dewijones92.totum.data.family.FamilyTold
import com.dewijones92.totum.data.family.FamilyWire
import com.dewijones92.totum.data.targets.TargetsJson
import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException

internal class FamilyRoutes(private val relay: FamilyRelay = FamilyRelay()) : Routes {
    override fun handles(path: String): Boolean = path in FamilyWire.PATHS

    override fun handle(exchange: HttpExchange, method: String, path: String) {
        if (method != "POST") return exchange.reply(NOT_FOUND, """{"error":"no such route: $method $path"}""")
        val body = exchange.requestBody.use { it.readNBytes(MOST_BYTES + 1) }
        if (body.size > MOST_BYTES) {
            Diag.warn(TAG, "dewidebug $path is over $MOST_BYTES bytes, so it is not passed on")
            return exchange.reply(TOO_LARGE, """{"error":"📦 That is too much at once"}""")
        }
        try {
            val answer = answerTo(path, body.decodeToString())
            if (answer == null) Diag.warn(TAG, "dewidebug $path has not the shape of a letter, so it is not passed on")
            exchange.reply(if (answer == null) BAD_REQUEST else OK, answer ?: """{"error":"not a letter"}""")
        } catch (failure: SerializationException) {
            Diag.warn(TAG, "dewidebug $path could not be read (${failure.javaClass.simpleName})")
            exchange.reply(BAD_REQUEST, """{"error":"unreadable"}""")
        }
    }

    private fun answerTo(path: String, text: String): String? {
        fun <A, B> passing(
            reads: KSerializer<A>,
            says: KSerializer<B>,
            allowed: (A) -> Boolean,
            how: (A) -> B,
        ): String? = TargetsJson.decodeFromString(reads, text).takeIf(allowed)
            ?.let { TargetsJson.encodeToString(says, how(it)) }
        return when (path) {
            FamilyWire.ASK ->
                passing(FamilyAsk.serializer(), FamilyPassed.serializer(), FamilyLimits::allows, relay::ask)
            FamilyWire.LISTEN ->
                passing(FamilyListen.serializer(), FamilyHeard.serializer(), FamilyLimits::allows, relay::listen)
            FamilyWire.LOOK ->
                passing(FamilyLook.serializer(), FamilySights.serializer(), FamilyLimits::allows, relay::look)
            FamilyWire.TELL -> passing(FamilyTold.serializer(), FamilyOk.serializer(), FamilyLimits::allows) {
                FamilyOk(relay.tell(it))
            }
            else -> passing(FamilyAnswer.serializer(), FamilyOk.serializer(), FamilyLimits::allows) {
                relay.answer(it)
                FamilyOk()
            }
        }
    }

    private companion object {
        const val TAG = "family"
        const val OK = 200
        const val BAD_REQUEST = 400
        const val NOT_FOUND = 404
        const val TOO_LARGE = 413
        const val MOST_BYTES = 1024 * 1024
    }
}
