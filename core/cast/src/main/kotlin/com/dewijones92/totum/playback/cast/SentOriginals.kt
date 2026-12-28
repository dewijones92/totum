package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Fetched
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.Without
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.InsteadOfIt
import com.dewijones92.totum.playback.cast.control.TakesFiles
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

internal class SentOriginals(
    private val tvs: CastTvPort,
    private val reach: CastReach,
    private val failures: CastFailures,
    private val boosts: (mediaId: String) -> Boolean,
    private val skipSilence: () -> Boolean,
    casts: (fetched: (mediaId: String, soFar: Fetched) -> Unit) -> OriginalCasts,
) {
    private val originals = casts { mediaId, soFar ->
        tvs.sendings(mediaId)?.about(mediaId) { copy(fetched = soFar) }
    }
    private val refused = ConcurrentHashMap.newKeySet<String>()

    val inUse: Boolean get() = originals.inUse

    fun open(
        item: CastItem,
        owner: String,
        token: String,
        base: String?,
        takes: TakesFiles,
    ): Original {
        val given = originals.open(item, owner, token, base, takes)
        if (given is Original.Given) {
            tell(item, given.file.kind)
            reach.handedOver(item.mediaId, token)
        }
        return given
    }

    private fun tell(item: CastItem, kind: FileKind) {
        val container = SendingFacts.containerOf(kind.type)
        SendingFacts(tvs).givenAsItIs(
            item.mediaId,
            relayed = true,
            itsPicture = if (kind.picture) {
                Part.Sent(SendingFacts.shapeOf(kind.codec, height = null).copy(container = container), Made.AsItIs)
            } else {
                SendingFacts.noPicture(item.listening)
            },
            itsSound = if (kind.picture) {
                SendingFacts.AS_IT_IS
            } else {
                Part.Sent(Shape(container = container), Made.AsItIs)
            },
            lacks = notIn(item, kind.picture),
        )
    }

    private fun notIn(item: CastItem, picture: Boolean): List<Without> = listOfNotNull(
        Extra.BOOST.takeIf { boosts(item.mediaId) },
        Extra.SILENCE_SKIPPING.takeIf { !picture && (item.skipsSilence ?: skipSilence()) },
    ).map { Without(it, Why(Reason.THE_ORIGINAL_IS_SENT)) }

    fun replyTo(request: HttpRequest): HttpReply? {
        val asked = originals.askedFor(request) ?: return null
        reach.reached(asked.mediaId, request.from)
        val reply = try {
            asked.reply(request)
        } catch (e: IOException) {
            failures.failed(asked.mediaId, "the original", SourceGone.orSame(asked.address, e))
            throw e
        }
        // A HEAD reads nothing from the file, so its answer does not say that the file is there.
        if (request.method == "HEAD") return reply
        failures.worked(asked.mediaId)
        if (replyStatus(reply) >= Http.CLIENT_ERROR) return reply
        tvs.sendings(asked.mediaId)?.fetches(asked)
        return asked.meter.counting(reply, request)
    }

    private fun SendingRecorder.fetches(asked: OriginalCasts.Entry) {
        val mediaId = asked.mediaId
        done(StepKind.ASKED_TO_PLAY, mediaId)
        if (asked.picture) done(StepKind.FETCHES_PICTURE, mediaId)
        done(StepKind.FETCHES_SOUND, mediaId)
        about(mediaId) { copy(without = notIn(asked.item, asked.picture)) }
    }

    fun loadOf(
        given: Original.Given,
        title: String,
        startAtMs: Long,
        otherWay: (atMs: Long) -> CastLoad?,
    ): CastLoad = CastLoad(given.url, given.type, title, startAtMs, given.file.kind.picture, given.file) { atMs ->
        val over = originals.refused(given.url)
        insteadOf(over) { otherWay(atMs) }?.let {
            InsteadOfIt(it, theDeviceWouldNot = over.why == OriginalRefusal.THE_DEVICE_WOULD_NOT)
        }
    }

    private fun insteadOf(over: RefusedOriginal, otherWay: () -> CastLoad?): CastLoad? {
        val mediaId = over.mediaId ?: return otherWay()
        val reason = when (over.why) {
            OriginalRefusal.THE_DEVICE_WOULD_NOT -> Reason.REFUSED
            OriginalRefusal.ITS_SOURCE_BROKE -> Reason.CANNOT_BE_READ
            // Any other way reads the same file, and by now the queue may be at the next item.
            OriginalRefusal.ITS_FILE_IS_GONE -> return null
        }
        tvs.sendings(mediaId)?.run {
            tryAnotherWay(mediaId, Why(reason))
            about(mediaId) { copy(without = emptyList()) }
        }
        refused.add(mediaId)
        return try {
            otherWay()
        } finally {
            refused.remove(mediaId)
        }
    }

    fun isRefused(mediaId: String): Boolean = mediaId in refused

    fun release(mediaId: String) = originals.release(mediaId)

    fun clear() = originals.clear()
}
