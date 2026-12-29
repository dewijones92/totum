package com.dewijones92.totum.data.words

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Asks a free service politely: the same question once, one question at a time, and none while the service wants
 * quiet. The answers are other people's words, so they stay in this device's cache.
 */
public class KeptAnswers(
    private val inner: HttpTextFetcher,
    private val dir: File,
    private val now: () -> Long = System::currentTimeMillis,
) : HttpTextFetcher {
    private val oneAtATime = Mutex()
    private var quietUntil = 0L

    override suspend fun fetch(url: HttpUrl): FetchResult = oneAtATime.withLock {
        withContext(Dispatchers.IO) {
            val file = File(dir, nameFor(url))
            kept(file)?.let { return@withContext FetchResult.Success(it) }
            val quietMs = quietUntil - now()
            if (quietMs > 0) {
                return@withContext FetchResult.Failure("the service asked for quiet", TOO_OFTEN, secondsOf(quietMs))
            }
            inner.fetch(url).also { answer ->
                when (answer) {
                    is FetchResult.Success -> if (isAnAnswer(answer.body)) keep(file, answer.body)
                    is FetchResult.Failure -> if (answer.httpStatus == TOO_OFTEN) beQuiet(answer.retryAfterS)
                }
            }
        }
    }

    /** The page of a hotel's Wi-Fi, or of a service that is down, must not stand in for the answer for months. */
    private fun isAnAnswer(body: String): Boolean = body.trimStart().startsWith("[")

    private fun beQuiet(seconds: Long?) {
        val wait = (seconds ?: QUIET_S).coerceIn(1, LONGEST_QUIET_S)
        quietUntil = now() + wait * MS_PER_SECOND
        Diag.warn("words", "dewidebug the service was asked too often; nothing is asked for $wait s [it said $seconds]")
    }

    private fun kept(file: File): String? = try {
        val body = file.takeIf { it.exists() }?.readText()
        val goodForMs = if (body?.trim() == NOTHING) NOTHING_FOR_MS else SOMETHING_FOR_MS
        body?.takeIf { now() - file.lastModified() < goodForMs }
    } catch (_: IOException) {
        null
    }

    private fun keep(file: File, body: String) {
        try {
            dir.mkdirs()
            val half = File(dir, "${file.name}.half")
            half.writeText(body)
            half.renameTo(file)
            file.setLastModified(now())
            dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP).forEach { it.delete() }
        } catch (e: IOException) {
            Diag.warn("words", "dewidebug an answer could not be kept", e)
        }
    }

    private fun nameFor(url: HttpUrl): String =
        MessageDigest.getInstance("SHA-256").digest(url.value.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun secondsOf(ms: Long): Long = (ms + MS_PER_SECOND - 1) / MS_PER_SECOND

    private companion object {
        const val NOTHING = "[]"
        const val TOO_OFTEN = 429
        const val KEEP = 300
        const val MS_PER_SECOND = 1_000L
        const val QUIET_S = 60L
        const val LONGEST_QUIET_S = 3_600L
        const val DAY_MS = 86_400_000L
        const val NOTHING_FOR_MS = 7 * DAY_MS
        const val SOMETHING_FOR_MS = 180 * DAY_MS
    }
}
