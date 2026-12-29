package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import com.dewijones92.totum.playback.isExpiredStatus
import java.io.IOException

/** Whether it is the source that does not give what a device was sent, so that the device refused nothing. */
internal class TheSource(
    private val get: (String, String?) -> UpstreamReply,
    private val lookMs: Long,
) {
    fun trouble(address: String, brokeOff: Boolean): WhyItFailed? = when {
        SourceGone.isGone(address) -> WhyItFailed(SourceGone.WORDS, reason = Reason.FILE_IS_GONE)
        !address.startsWith("http") || CastStreamServer.isAList(address) -> null
        else -> asked(address) ?: notReached("its source broke off").takeIf { brokeOff }
    }

    private fun asked(address: String): WhyItFailed? {
        val answer = awaiting("the question whether the source is still there", lookMs, letItFinish = true) {
            listOfNotNull(saidNoAt(address))
        }
        return if (answer == null) notReached("its source did not answer in time") else answer.firstOrNull()
    }

    private fun saidNoAt(address: String): WhyItFailed? = try {
        val reply = get(address, "bytes=0-0")
        reply.body().close()
        when {
            !reply.failed -> null
            isExpiredStatus(reply.status) ->
                WhyItFailed("its address ran out (${reply.status})", reason = Reason.ADDRESS_RAN_OUT)
            else -> notReached("its source answers ${reply.status}")
        }
    } catch (e: IOException) {
        notReached("its source does not answer: ${e.message}")
    }

    private fun notReached(why: String) = WhyItFailed(why, reason = Reason.SOURCE_NOT_REACHED)
}
