package com.dewijones92.totum.cli.serve.relay

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.io.InputStream

/** Passes on a sound that is one plain file on the web, such as a podcast, and leaves everything else to the player. */
internal class OrdinarySounds(private val fetch: SourceFetch = SourceFetch()) {

    fun carries(url: String): Boolean {
        val address = url.toHttpUrlOrNull() ?: return false
        return url.none(Char::isISOControl) && !hasALogin(address) && !address.host.endsWith("googlevideo.com") &&
            extensionOf(url) !in PLAYLISTS
    }

    fun extensionOf(url: String): String? = url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()
        ?.substringAfterLast('.', "")?.lowercase()?.takeIf(EXTENSION::matches)

    fun reply(label: String, url: String, sound: RelayedSound, request: HttpRequest): HttpReply {
        val answer = try {
            fetch.get(url, request.header("range"), request::header)
        } catch (e: IOException) {
            return notOpened(url, sound, e)
        }
        val why = answer.whyNotRelayed()
        val first = answer.first
        val length = answer.length
        val total = answer.total
        if (why != null || first == null || length == null || total == null) {
            answer.close()
            return notPassedOn(url, sound, answer.status, "$why")
        }
        Diag.log(
            "sound",
            "dewidebug $label: ${request.method} passed on [status=${answer.status} type=${answer.type} " +
                "from=$first promised=$length of $total]",
        )
        if (request.method == "HEAD") answer.close()
        return HttpReply.Stream(answer.status, answer.type, length, answer.passedOn) {
            HealingRead(sound, first, length, total, answer.body) { at ->
                theRest(url, "bytes=$at-${first + length - 1}", request, answer, at)
            }
        }
    }

    private fun theRest(url: String, range: String, asked: HttpRequest, before: SourceAnswer, at: Long): InputStream {
        val answer = fetch.get(url, range, asked::header)
        val wrong = answer.whyNotTheRestOf(before, at) ?: return answer.body
        answer.close()
        throw wrong
    }

    private fun notOpened(url: String, sound: RelayedSound, why: IOException): HttpReply = when {
        why is SourceRefused -> refused(sound, why)
        why is AtHome || sound.untouched ->
            theSourceItself(url, sound, "it was not opened (${why.javaClass.simpleName})")
        else -> plain(BAD_GATEWAY)
    }

    private fun notPassedOn(url: String, sound: RelayedSound, status: Int, why: String): HttpReply = when {
        status in SourceAnswer.REFUSALS -> refused(sound, SourceRefused(status))
        status >= SERVER_ERROR -> plain(status)
        else -> theSourceItself(url, sound, why)
    }

    private fun refused(sound: RelayedSound, by: SourceRefused): HttpReply {
        sound.refused(by)
        return plain(by.status)
    }

    private fun theSourceItself(url: String, sound: RelayedSound, why: String): HttpReply {
        sound.leaveToThePlayer(why)
        return HttpReply.Bytes(FOUND, "text/plain", ByteArray(0), mapOf("Location" to url))
    }

    private fun hasALogin(address: HttpUrl): Boolean = address.username.isNotEmpty() || address.password.isNotEmpty()

    companion object {
        private const val FOUND = 302
        private const val SERVER_ERROR = 500
        private const val BAD_GATEWAY = 502
        private val EXTENSION = Regex("[a-z0-9]{1,5}")
        private val PLAYLISTS = setOf("m3u", "m3u8", "pls", "mpd", "xspf", "asx")

        fun plain(status: Int): HttpReply = HttpReply.Bytes(status, "text/plain", ByteArray(0))
    }
}
