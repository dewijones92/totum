package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.cli.serve.Routes
import com.dewijones92.totum.cli.serve.query
import com.dewijones92.totum.cli.serve.queryAll
import com.dewijones92.totum.cli.serve.reply
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.targets.DevicePlacesAsk
import com.dewijones92.totum.data.targets.PHONE_ID_HEADER
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetPlaysAnswer
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetRevisions
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.domain.KaraokeIds
import com.sun.net.httpserver.HttpExchange
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.serializer

internal class TargetRoutes(
    private val decks: TargetDecks,
    private val browserAddress: () -> String? = { null },
    private val acceptHanded: suspend (TargetQueueRequest) -> Unit = {},
    private val karaoke: KaraokeSongs? = null,
) : Routes {
    private val lists = AnsweredLists()
    private val reads = TargetReadTally()
    private val writes = TargetReadTally("POST /targets/queue and /targets/control")

    override fun handles(path: String): Boolean = path in PATHS

    override fun handle(exchange: HttpExchange, method: String, path: String) = runBlocking {
        when {
            method == "GET" && path == "/targets" -> list(exchange)
            method == "GET" && path == "/targets/plays" -> plays(exchange)
            method != "POST" -> exchange.reply(NOT_FOUND, """{"error":"no such route"}""")
            path == "/targets/queue" -> withDeck(exchange, TargetQueueRequest.serializer()) { deck, request ->
                val began = System.currentTimeMillis()
                refuseWhatCannotPlay(request)
                acceptHanded(request)
                when (val result = deck.accept(request)) {
                    is EnqueueResult.Accepted -> {
                        val start = decks.startInBackground(deck)
                        val wait = if (request.understandsStarting) GRACE_MS else OLD_PHONE_WAIT_MS
                        withTimeoutOrNull(wait) { start.join() }
                        deck.state().also {
                            Diag.log(
                                "targets",
                                "POST /targets/queue ${request.mode} ${request.items.size} answered after " +
                                    "${System.currentTimeMillis() - began}ms, starting=${it.starting} " +
                                    "playing=${it.playing} (phone understands starting=" +
                                    "${request.understandsStarting}, waited at most ${wait}ms)",
                            )
                        }
                    }
                    is EnqueueResult.Refused -> throw Refusal(result.why)
                }
            }
            path == "/targets/control" ->
                withDeck(exchange, TargetControl.serializer()) { deck, control -> controlled(deck, control) }
            else -> exchange.reply(NOT_FOUND, """{"error":"no such route"}""")
        }
    }

    private suspend fun list(exchange: HttpExchange) {
        val asked = exchange.queryAll("have")
        val have = TargetRevisions.decodeHave(asked)
        val held = decks.all()
        val answered = TargetRevisions.answer(held, have, marksOf(exchange), lists)
        val answer =
            TargetsAnswer(answered, browserAddress(), queueEdits = QueueEdit.VERSION, karaoke = karaoke != null)
        val body = TargetsJson.encodeToString(TargetsAnswer.serializer(), answer)
        reads.note(asked.size, have.size, held, answered, body.length)
        exchange.reply(OK, body)
    }

    private fun plays(exchange: HttpExchange) {
        val asked = exchange.query("after")
        val after = asked?.toLongOrNull()
        if (asked != null && after == null) {
            Diag.warn("targets", "dewidebug plays journal: ?after=${asked.take(LOGGED)} is not a number")
            return exchange.reply(BAD_REQUEST, """{"error":"after must be a whole number"}""")
        }
        val answer = decks.playsAfter(after, placesAsk(exchange))
        if (answer == null) {
            Diag.warn("targets", "dewidebug plays journal: asked for, but this server keeps none")
            return exchange.reply(NOT_FOUND, """{"error":"no such route: GET /targets/plays"}""")
        }
        exchange.reply(OK, TargetsJson.encodeToString(TargetPlaysAnswer.serializer(), answer))
    }

    private fun placesAsk(exchange: HttpExchange): DevicePlacesAsk? {
        val after = exchange.query("places")?.toLongOrNull() ?: return null
        val phoneId = exchange.requestHeaders.getFirst(PHONE_ID_HEADER)?.takeIf { it.length in 1..LONGEST_ID }
        return phoneId?.let { DevicePlacesAsk(it, after) }
    }

    private suspend fun <T> withDeck(
        exchange: HttpExchange,
        serializer: KSerializer<T>,
        act: suspend (TargetDeck, T) -> TargetState,
    ) {
        val id = exchange.query("id") ?: return exchange.reply(BAD_REQUEST, """{"error":"which target? (?id=)"}""")
        val text = exchange.requestBody.bufferedReader().readText()
        val body = runCatching { TargetsJson.decodeFromString(serializer, text) }.getOrElse {
            noteUnreadable(exchange.requestURI.path, text, it)
            return exchange.reply(BAD_REQUEST, """{"error":"unreadable request"}""")
        }
        val deck = decks.deck(id) ?: return exchange.reply(NOT_FOUND, """{"error":"❌ No target $id"}""")
        try {
            val answered = act(deck, body)
            decks.noteAnswered(answered)
            exchange.reply(OK, stateFor(exchange, answered))
        } catch (stale: StaleEdit) {
            val state = if (id in marksOf(exchange)) "" else ""","state":""" + stateFor(exchange, stale.state)
            exchange.reply(
                CONFLICT,
                """{"error":"⚠️ The queue changed since you looked; showing it again"$state}""",
            )
        } catch (refused: Refusal) {
            exchange.reply(
                UNPROCESSABLE,
                """{"error":${AskJson.encodeToString(String.serializer(), refused.message)}}"""
            )
        }
    }

    private suspend fun refuseWhatCannotPlay(request: TargetQueueRequest) {
        karaoke?.refusal(request)?.let { throw Refusal(it) }
    }

    private suspend fun controlled(deck: TargetDeck, control: TargetControl): TargetState {
        control.karaoke?.let { karaoke?.hear(it) }
        return deck.control(control)
    }

    /** What was sent can name a karaoke song and its page, also in escapes, and so can the error about it. */
    private fun noteUnreadable(path: String, text: String, error: Throwable) {
        val json = try {
            TargetsJson.parseToJsonElement(text).toString()
        } catch (_: SerializationException) {
            null
        }
        val unquoted = when {
            json == null -> "that is no JSON"
            KARAOKE in text.lowercase() || KARAOKE in json.lowercase() -> "about karaoke"
            else -> return Diag.warn("targets", "unreadable $path: ${text.take(LOGGED)}", error)
        }
        Diag.warn("targets", "unreadable $path $unquoted: ${text.length} chars, ${error.javaClass.simpleName}")
    }

    private fun stateFor(exchange: HttpExchange, state: TargetState): String {
        val asked = exchange.queryAll("have")
        val have = TargetRevisions.decodeHave(asked)
        val held = listOf(state)
        val answered = TargetRevisions.answer(held, have, marksOf(exchange), lists)
        val body = TargetsJson.encodeToString(TargetState.serializer(), answered.single())
        writes.note(asked.size, have.size, held, answered, body.length)
        return body
    }

    private fun marksOf(exchange: HttpExchange) = TargetRevisions.decodeMarks(exchange.queryAll("mark"))

    private class Refusal(override val message: String) : RuntimeException(message)

    private companion object {
        const val OK = 200
        const val BAD_REQUEST = 400
        const val NOT_FOUND = 404
        const val CONFLICT = 409
        const val UNPROCESSABLE = 422
        const val LOGGED = 300
        const val KARAOKE = KaraokeIds.SOURCE_NAME
        const val LONGEST_ID = 100
        const val GRACE_MS = 1_500L
        const val OLD_PHONE_WAIT_MS = 55_000L
        val PATHS = setOf("/targets", "/targets/queue", "/targets/control", "/targets/plays")
    }
}
