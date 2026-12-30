package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Fetched
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.Without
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
    ): Original = when (val look = look(item, owner, base, takes, anyway = false)) {
        is Look.None -> Original.None(look.why)
        is Look.Whole -> look.unless?.let { Original.None(originals.noneOf(item, it, look.kind).why) }
            ?: give(look, owner, token, again = false)
    }

    fun look(item: CastItem, owner: String, base: String?, takes: TakesFiles, anyway: Boolean): Look =
        originals.look(item, owner, base, takes, anyway)

    fun give(look: Look.Whole, owner: String, token: String, again: Boolean): Original.Given =
        originals.give(look, owner, token).also {
            tell(look, again)
            reach.handedOver(look.item.mediaId, token)
        }

    private fun tell(look: Look.Whole, again: Boolean) {
        val item = look.item
        val kind = look.kind
        val container = SendingFacts.containerOf(kind.type)
        SendingFacts(tvs).givenAsItIs(
            if (kind.picture) item else item.copy(defaultSubtitleLanguage = null),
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
            captions = look.captions,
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
        asked.subtitles(request)?.let { words ->
            val status = replyStatus(words)
            when {
                status >= Http.CLIENT_ERROR ->
                    Diag.warn("cast", "dewidebug ${asked.mediaId}: its captions could not be fetched [status=$status]")
                request.method != "HEAD" -> tvs.sendings(asked.mediaId)?.readsTheWords(asked)
            }
            return words
        }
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

    /** Also by a device that said that it reads none. */
    private fun SendingRecorder.readsTheWords(asked: OriginalCasts.Entry) = about(asked.mediaId) {
        val given = withCaptions(asked.item.subtitlesOn, CaptionsGo.Beside)
        given.copy(captions = given.captions?.copy(fetched = true))
    }

    private fun SendingRecorder.fetches(asked: OriginalCasts.Entry) {
        val mediaId = asked.mediaId
        done(StepKind.ASKED_TO_PLAY, mediaId)
        if (asked.picture) done(StepKind.FETCHES_PICTURE, mediaId)
        if (!asked.item.isStill) done(StepKind.FETCHES_SOUND, mediaId)
        about(mediaId) {
            copy(without = notIn(asked.item, asked.picture) + without.filter { it.extra == Extra.CAPTIONS })
        }
    }

    fun captionsOf(mediaId: String): CaptionsGiven? = originals.captionsOf(mediaId)

    fun brokeOff(url: String): Boolean = originals.brokeOff(url)

    fun release(mediaId: String) = originals.release(mediaId)

    fun clear() = originals.clear()
}
