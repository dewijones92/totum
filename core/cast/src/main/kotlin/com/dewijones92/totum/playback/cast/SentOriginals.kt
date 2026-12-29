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
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.TakesFiles
import java.io.IOException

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

    val inUse: Boolean get() = originals.inUse

    fun open(
        item: CastItem,
        owner: String,
        token: String,
        base: String?,
        takes: TakesFiles,
    ): Original {
        val given = originals.open(item, owner, token, base, takes)
        if (given is Original.Given) handOver(item, given.file.kind, token, again = false)
        return given
    }

    fun look(item: CastItem, base: String?, takes: TakesFiles, anyway: Boolean): Look =
        originals.look(item, base, takes, anyway)

    /** [owner] gets what is at [url] now, so what it had before may go. */
    fun goes(owner: String, url: String?) = originals.letGoOfOthers(owner, than = url?.let(OriginalCasts::tokenOf))

    fun give(look: Look.Whole, owner: String, token: String, again: Boolean): Original.Given =
        originals.give(look, owner, token).also { handOver(look.item, look.kind, token, again) }

    private fun handOver(item: CastItem, kind: FileKind, token: String, again: Boolean) {
        tell(item, kind, again)
        reach.handedOver(item.mediaId, token)
    }

    private fun tell(item: CastItem, kind: FileKind, again: Boolean) {
        val container = SendingFacts.containerOf(kind.type)
        SendingFacts(tvs).givenAsItIs(
            item.mediaId,
            relayed = true,
            itsPicture = if (kind.picture) {
                Part.Sent(SendingFacts.shapeOf(kind.codec, height = null).copy(container = container), Made.AsItIs)
            } else {
                SendingFacts.noPicture(item)
            },
            itsSound = when {
                kind.still -> Part.NotThere
                kind.picture -> Part.Sent(Shape(codec = SendingFacts.nameOfSound(kind.sound)), Made.AsItIs)
                else -> Part.Sent(Shape(container = container), Made.AsItIs)
            },
            lacks = notIn(item, kind.picture),
            again = again,
        )
    }

    private fun notIn(item: CastItem, picture: Boolean): List<Without> = listOfNotNull(
        Extra.BOOST.takeIf { boosts(item.mediaId) },
        Extra.SILENCE_SKIPPING.takeIf { !picture && (item.skipsSilence ?: skipSilence()) },
    ).map { Without(it, Why(Reason.THE_ORIGINAL_IS_SENT)) }

    fun replyTo(request: HttpRequest): HttpReply? {
        val asked = originals.askedFor(request) ?: return null
        reach.reached(asked.mediaId, request.from)
        asked.subtitles(request)?.let { return it }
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
        if (!asked.item.isStill) done(StepKind.FETCHES_SOUND, mediaId)
        about(mediaId) { copy(without = notIn(asked.item, asked.picture)) }
    }

    fun hasSubtitlesBeside(mediaId: String): Boolean = originals.hasSubtitlesBeside(mediaId)

    fun brokeOff(url: String): Boolean = originals.brokeOff(url)

    fun release(mediaId: String) = originals.release(mediaId)

    fun letGo(token: String) = originals.letGo(token)

    fun clear() = originals.clear()
}
