package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

public class HomePiCall(
    private val client: OkHttpClient,
    private val token: () -> String,
    private val diagTag: String = DEFAULT_TAG,
    private val misses: PiRouteMisses = PiRouteMisses.process,
    /** False where an answer holds names, labels or addresses: then the log is told that it was bad, and not how. */
    private val quotesAnswers: Boolean = true,
    /** True where a POST is a question too, so that a cancel cuts it off. */
    private val onlyAsks: Boolean = false,
) {
    public suspend fun <T> call(
        what: String,
        request: () -> Request.Builder,
        serializer: KSerializer<T>,
    ): HomeAnswer<T> = call(what, request) { AskJson.decodeFromString(serializer, it) }

    public suspend fun <T> call(
        what: String,
        request: () -> Request.Builder,
        read: (String) -> T,
    ): HomeAnswer<T> =
        withContext(Dispatchers.IO) {
            val signedInToken = token()
            if (signedInToken.isBlank()) {
                Diag.warn(diagTag, "$what not sent: no home-server token")
                return@withContext HomeAnswer.No(NOT_SIGNED_IN)
            }
            val built = request().header(HomeServerAuth.HEADER, signedInToken).build()
            val sent = client.newCall(built)
            try {
                // A cancel cuts off a question. A command may have been done already, so its answer is waited for.
                if (onlyAsks || built.method == "GET") {
                    sent.await { answerOf(what, it, read) }
                } else {
                    sent.execute().use { answerOf(what, it, read) }
                }
            } catch (e: IOException) {
                Diag.warn(diagTag, "$what failed", e)
                HomeAnswer.No(DID_NOT_ANSWER, unreachable = true)
            }
        }

    private fun <T> answerOf(what: String, response: Response, read: (String) -> T): HomeAnswer<T> {
        val text = response.body.string()
        if (response.isSuccessful) {
            return runCatching { HomeAnswer.Ok(read(text)) }.getOrElse {
                val why = it.takeIf { quotesAnswers }
                Diag.warn(diagTag, "$what -> unreadable answer: ${quoted(text)}", why)
                HomeAnswer.No(MADE_NO_SENSE)
            }
        }
        Diag.warn(diagTag, "$what -> HTTP ${response.code}: ${quoted(text)}")
        val error = errorOf(text)
        val tooOld = isUnknownRoute(error)
        if (tooOld) misses.record(what)
        return HomeAnswer.No(
            reasonFor(response.code, error),
            response.code,
            piTooOld = tooOld,
            notSetUp = NotSetUpAnswer.isSaidIn(text),
        )
    }

    private fun quoted(answer: String): String =
        if (quotesAnswers) answer.take(LOGGED) else "${answer.length} character(s), not quoted"

    private fun errorOf(text: String): String? =
        runCatching { AskJson.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()

    public companion object {
        public fun isUnknownRoute(error: String?): Boolean =
            error != null && error.trim().startsWith(UNKNOWN_ROUTE, ignoreCase = true)

        public fun reasonFor(code: Int, error: String?): String = when {
            isUnknownRoute(error) -> NEEDS_UPDATING
            error != null -> emojiLed(error)
            else -> saidNo(code)
        }

        private fun saidNo(code: Int) = "❌ The home server said no (HTTP $code)"

        internal fun isOwnSentence(reason: String, code: Int?): Boolean =
            reason in OWN_SENTENCES || code != null && reason == saidNo(code)

        public fun emojiLed(reason: String): String {
            val text = reason.trim()
            val first = text.codePointAt(0)
            val drawnAsEmoji = text.getOrNull(Character.charCount(first)) == VARIATION_SELECTOR_16
            val plainWord = first < ASCII || Character.isLetterOrDigit(first) && !drawnAsEmoji
            return if (plainWord) "❌ $text" else text
        }

        private const val ASCII = 128
        private const val VARIATION_SELECTOR_16 = '️'
        public const val NOT_SIGNED_IN: String = "❌ Not signed in to the home server"
        public const val DID_NOT_ANSWER: String = "❌ The home server didn't answer"
        public const val MADE_NO_SENSE: String = "❌ The home server's answer made no sense"
        public const val NEEDS_UPDATING: String = "⚠️ The home server needs updating for this"
        private val OWN_SENTENCES = setOf(NOT_SIGNED_IN, DID_NOT_ANSWER, MADE_NO_SENSE, NEEDS_UPDATING)
        private const val UNKNOWN_ROUTE = "no such route"
        private const val DEFAULT_TAG = "home"
        private const val LOGGED = 200
    }
}
