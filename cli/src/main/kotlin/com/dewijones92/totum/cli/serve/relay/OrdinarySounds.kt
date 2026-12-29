package com.dewijones92.totum.cli.serve.relay

import com.dewijones92.totum.cli.serve.KaraokeHidden
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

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
        if (answer.status != SourceAnswer.NO_SUCH_RANGE && sound.whyNotTheRest(answer, firstByteOf(request)) != null) {
            answer.close()
            return plain(BAD_GATEWAY)
        }
        val why = answer.whyNotRelayed()
        val part = answer.part
        if (why != null || part == null) {
            answer.close()
            return notPassedOn(url, sound, answer, "$why")
        }
        Diag.log(
            "sound",
            "dewidebug $label: ${request.method} passed on [status=${answer.status} type=${answer.type} " +
                "from=${part.first} promised=${part.length} of ${part.total}]",
        )
        if (request.method == "HEAD") answer.close()
        return HttpReply.Stream(answer.status, answer.type, part.length, answer.passedOn) {
            HealingRead(sound, part.first, part.length, part.total, answer.body, answer) { at ->
                val rest = theRest(url, "bytes=$at-${part.first + part.length - 1}", request, answer, at)
                sound.joins(rest, at, "the relay")
                rest.body
            }
        }
    }

    private fun firstByteOf(request: HttpRequest): Long? =
        request.header("range")?.let(FROM_BYTE::find)?.groupValues?.get(1)?.toLongOrNull()

    private fun theRest(url: String, range: String, asked: HttpRequest, before: SourceAnswer, at: Long): SourceAnswer {
        val answer = fetch.get(url, range, asked::header)
        val wrong = answer.whyNotTheRestOf(before, at) ?: return answer
        answer.close()
        throw wrong
    }

    private fun notOpened(url: String, sound: RelayedSound, why: IOException): HttpReply = when {
        why is SourceRefused -> refused(sound, why)
        why is AtHome || sound.untouched ->
            theSourceItself(url, sound, "it was not opened (${why.javaClass.simpleName})")
        else -> plain(BAD_GATEWAY)
    }

    private fun notPassedOn(url: String, sound: RelayedSound, answer: SourceAnswer, why: String): HttpReply {
        val refusal = SourceAnswer.refusalIn(answer.status)
        return when {
            answer.status == SourceAnswer.NO_SUCH_RANGE -> plain(answer.status, answer.passedOn)
            refusal is SourceRefused -> refused(sound, refusal)
            answer.status >= SERVER_ERROR -> plain(answer.status)
            else -> theSourceItself(url, sound, why)
        }
    }

    private fun refused(sound: RelayedSound, by: SourceRefused): HttpReply {
        sound.refused(by)
        return plain(by.status)
    }

    private fun theSourceItself(url: String, sound: RelayedSound, why: String): HttpReply {
        if (KaraokeHidden.isFile(url)) {
            sound.cannotPlay(why)
            return plain(BAD_GATEWAY)
        }
        sound.leaveToThePlayer(why)
        return HttpReply.Bytes(FOUND, "text/plain", ByteArray(0), mapOf("Location" to url))
    }

    private fun hasALogin(address: HttpUrl): Boolean = address.username.isNotEmpty() || address.password.isNotEmpty()

    companion object {
        private const val FOUND = 302
        private const val SERVER_ERROR = 500
        private const val BAD_GATEWAY = 502
        private val FROM_BYTE = Regex("""^bytes=(\d+)-""")
        private val EXTENSION = Regex("[a-z0-9]{1,5}")
        private val PLAYLISTS = setOf("m3u", "m3u8", "pls", "mpd", "xspf", "asx")

        fun plain(status: Int, headers: Map<String, String> = emptyMap()): HttpReply =
            HttpReply.Bytes(status, "text/plain", ByteArray(0), headers)
    }
}
