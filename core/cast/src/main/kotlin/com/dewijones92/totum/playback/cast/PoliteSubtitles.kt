package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.isYouTubeApi
import java.net.URL

public class PoliteSubtitles(
    private val gate: () -> PoliteGate?,
    private val fetch: (String, String?) -> UpstreamReply = Upstream::get,
    private val now: () -> Long = System::currentTimeMillis,
) {

    public fun get(url: String, range: String?): UpstreamReply {
        val address = URL(url)
        val gate = gate()?.takeIf { isYouTubeApi(address.host) } ?: return fetch(url, range)
        val pausedMs = (gate.slowDown.value?.untilMs ?: 0) - now()
        if (pausedMs > SHORT_PAUSE_MS) {
            Diag.log("cast", "dewidebug subtitles not asked for: YouTube asked for a pause, ${pausedMs}ms of it left")
            return UpstreamReply(TOO_MANY_REQUESTS, "text/vtt", null, 0) { ByteArray(0).inputStream() }
        }
        val what = "${address.host}${address.path}"
        val reply = gate.pass(what) { fetch(url, range) }
        if (reply.status == TOO_MANY_REQUESTS) {
            gate.tooManyRequests(what, retryAfterMs = null)
        } else if (!reply.failed) {
            gate.served()
        }
        return reply
    }

    private companion object {
        const val TOO_MANY_REQUESTS = 429
        const val SHORT_PAUSE_MS = 2_000L
    }
}
