package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.CanPlay
import com.dewijones92.totum.playback.cast.control.UpnpAnswer
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger

internal class TvLine(
    private val way: TvWay,
    private val facts: TvFacts,
    private val canPlay: () -> CanPlay?,
) {
    private val tab = TvPairing.randomId()
    private val unanswered = AtomicInteger()
    private var toldItIsLong = false

    val phoneId: String get() = way.phoneId
    val phone: String get() = way.toWhom
    val inLogs: String get() = way.inLogs
    val homeKey: HomeKey? get() = way.homeKey

    fun hello(): UpnpAnswer? = call(
        "hello",
        "name" to facts.name,
        "codecs" to facts.codecs,
        "height" to facts.height?.toString().orEmpty(),
        "plays" to whatItPlays(),
    )

    private fun whatItPlays(): String {
        val said = canPlay()?.onTheWire().orEmpty()
        val chars = URLEncoder.encode(said, "UTF-8").length
        if (chars <= MOST_CHARS) return said
        if (!toldItIsLong) {
            toldItIsLong = true
            Diag.warn(TAG, "dewidebug what this TV plays takes $chars characters, too many for a phone; not said")
        }
        return ""
    }

    fun poll(after: Long): UpnpAnswer? = attempt("poll", listOf("after" to after.toString()), way::poll)

    fun call(name: String, vararg says: Pair<String, String>): UpnpAnswer? =
        attempt(name, says.asList()) { way.call(name, it) }

    fun sentAway(answer: UpnpAnswer): Boolean = way.sentAway(answer)

    fun ownAddress(url: String): String? {
        val given = runCatching { URI(url) }.getOrNull() ?: return null
        val path = given.rawPath.orEmpty()
        if (STREAM_PATHS.none(path::startsWith)) return null
        return way.base + path + given.rawQuery?.let { "?$it" }.orEmpty()
    }

    private fun attempt(
        name: String,
        says: List<Pair<String, String>>,
        send: (List<Pair<String, String>>) -> UpnpAnswer,
    ): UpnpAnswer? = try {
        send(listOf("id" to facts.id, "tab" to tab) + says).also { unanswered.set(0) }
    } catch (e: IOException) {
        val inARow = unanswered.incrementAndGet()
        if (inARow == 1 || inARow % LOG_EVERY == 0) {
            val why = "${e.javaClass.simpleName}: ${e.message}"
            Diag.warn(TAG, "dewidebug $inLogs did not answer $name ($why) [in a row=$inARow]")
        }
        null
    }

    private companion object {
        const val TAG = "tv-receiver"
        const val LOG_EVERY = 20
        const val MOST_CHARS = 12 * 1024
        val STREAM_PATHS = listOf("/c/", "/p/")
    }
}
