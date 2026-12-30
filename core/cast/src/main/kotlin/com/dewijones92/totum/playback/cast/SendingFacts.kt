package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.Unseen
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.Without
import com.dewijones92.totum.playback.cast.control.Sounds

/**
 * What the stream server finds out and does, in the words of the one model (`Sending`). It decides nothing. Where no
 * device keeps a recorder it says nothing.
 */
@Suppress("TooManyFunctions")
internal class SendingFacts(
    private val tvs: CastTvPort,
    private val boosts: (mediaId: String) -> Boolean = { false },
) {

    /** [again] is for the same item sent another way, after [SendingRecorder.tryAnotherWay]. */
    fun opened(mediaId: String, soFar: Part, again: Boolean) = tell(mediaId) {
        if (!again) begin(mediaId)
        about(mediaId) { copy(picture = soFar) }
        going(StepKind.MADE_READY, mediaId)
    }

    fun repackaging(mediaId: String, percent: Int) = tell(mediaId) {
        about(mediaId) { copy(picture = Part.Sent(Shape(), Made.Repackaged(to = Container.MP4.name))) }
        going(StepKind.MADE_READY, mediaId, percent)
    }

    /** With no picture [sent], what [picture] said about it stays. [on] are the captions that its pieces show. */
    fun madeReady(mediaId: String, sent: Part.Sent?, itsSound: Part, on: CastSubtitleSource?) = tell(mediaId) {
        val go = if (sent != null) CaptionsGo.InThePieces else CaptionsGo.Nowhere(Reason.PICTURE_COULD_NOT_BE_LOADED)
        about(mediaId) { copy(picture = sent ?: picture.unlessSent(), sound = itsSound).withCaptions(on, go) }
        if (sent == null) notNeeded(StepKind.FETCHES_PICTURE, mediaId)
        done(StepKind.MADE_READY, mediaId)
    }

    /** The item has no picture, or the device does not get it. */
    fun picture(mediaId: String, notSent: Part) = tell(mediaId) {
        about(mediaId) { copy(picture = notSent) }
        notNeeded(StepKind.FETCHES_PICTURE, mediaId)
    }

    /** Unless it is [relayed], the device gets the address of the source, so nothing of it passes through here. */
    fun givenAsItIs(
        item: CastItem,
        relayed: Boolean = false,
        itsPicture: Part = AS_IT_IS,
        itsSound: Part = AS_IT_IS,
        lacks: List<Without> = boostLeftOut(item.mediaId),
        captions: CaptionsGo = CaptionsGo.Nowhere(Reason.THE_ORIGINAL_IS_SENT),
        again: Boolean = false,
    ) = tell(item.mediaId) {
        val mediaId = item.mediaId
        if (!again) begin(mediaId)
        about(mediaId) {
            copy(
                picture = itsPicture,
                sound = itsSound,
                without = lacks,
                from = if (relayed) from else ComesFrom.INTERNET,
            ).withCaptions(item.subtitlesOn, captions)
        }
        notNeeded(StepKind.MADE_READY, mediaId)
        if (itsPicture !is Part.Sent) notNeeded(StepKind.FETCHES_PICTURE, mediaId)
        if (!relayed) {
            cannotSee(StepKind.FETCHES_PICTURE, Unseen.FETCHED_ELSEWHERE, mediaId)
            cannotSee(StepKind.FETCHES_SOUND, Unseen.FETCHED_ELSEWHERE, mediaId)
        }
    }

    /**
     * A sound that goes as it is hears nothing of the boost, and the device may not ask for more for a long time. While
     * [mediaId] plays, the device can have the one after it already, so that one is told too.
     */
    fun boostSwitched(mediaId: String) = tell(mediaId) {
        aboutEach { id ->
            val goesAsItIs = (sound as? Part.Sent)?.made == Made.AsItIs
            Diag.log("cast", "dewidebug $id: boost=${boosts(id)} now; its sound goes as it is=$goesAsItIs")
            if (goesAsItIs) copy(without = boostLeftOut(id) + without.filter { it.extra != Extra.BOOST }) else this
        }
    }

    /** [given] is null where other captions would not come with a new sending. */
    fun captionsToChoose(item: CastItem, given: CaptionsGiven?, stillBeingSaved: Boolean) = tell(item.mediaId) {
        val mayMissSome = stillBeingSaved && item.defaultSubtitleLanguage != null
        about(item.mediaId) {
            val told = copy(captionOffer = given?.languages.orEmpty())
            val areMissing = mayMissSome && captions == null && without.none { it.extra == Extra.CAPTIONS }
            val later = Without(Extra.CAPTIONS, Why(Reason.CAPTIONS_ARE_BEING_SAVED))
            if (areMissing) told.copy(without = without + later) else told
        }
    }

    /** Found out once the device has asked for the stream. */
    fun captionsAreLeftOut(item: CastItem) = tell(item.mediaId) {
        about(item.mediaId) { withCaptions(item.subtitlesOn, CaptionsGo.Nowhere(Reason.THE_ORIGINAL_IS_SENT)) }
    }

    fun boostLeftOut(mediaId: String): List<Without> =
        if (boosts(mediaId)) listOf(Without(Extra.BOOST, Why(Reason.THE_ORIGINAL_IS_SENT))) else emptyList()

    fun noAddress(mediaId: String) = tell(mediaId) {
        begin(mediaId)
        failed(StepKind.MADE_READY, Why(Reason.NO_ADDRESS), mediaId)
    }

    /**
     * The device asked for [what] and got it. Picture and sound of a relayed stream can come in the same pieces, so
     * there the start counts for both.
     */
    fun fetched(mediaId: String, what: String) = tell(mediaId) {
        when {
            what == HlsRelay.ENTRY -> {
                done(StepKind.ASKED_TO_PLAY, mediaId)
                done(StepKind.FETCHES_PICTURE, mediaId)
                done(StepKind.FETCHES_SOUND, mediaId)
            }
            CastFormat.isManifest(what) -> {
                done(StepKind.ASKED_TO_PLAY, mediaId)
                going(StepKind.FETCHES_PICTURE, mediaId)
                going(StepKind.FETCHES_SOUND, mediaId)
            }
            what.startsWith("video") -> done(StepKind.FETCHES_PICTURE, mediaId)
            what.startsWith("audio/") && what != SOUND_START -> done(StepKind.FETCHES_SOUND, mediaId)
            SubtitleFiles.isText(what) -> about(mediaId) { copy(captions = captions?.copy(fetched = true)) }
        }
    }

    fun fetchesNow(mediaId: String, height: Int) = tell(mediaId) {
        about(mediaId) {
            val sent = picture as? Part.Sent
            if (sent == null) this else copy(picture = sent.copy(heightNow = height.takeIf { it != sent.what.height }))
        }
    }

    fun asksForNothing(mediaId: String) = tell(mediaId) { hangs(StepKind.FETCHES_SOUND, mediaId) }

    fun cannotFetch(mediaId: String, why: Why) = tell(mediaId) { failed(StepKind.FETCHES_SOUND, why, mediaId) }

    /** [what] is what the device asked for and did not get. */
    fun failed(mediaId: String, what: String, why: Why) = tell(mediaId) {
        failed(if (CastFormat.isManifest(what)) StepKind.MADE_READY else StepKind.FETCHES_SOUND, why, mediaId)
    }

    /** What failed because of [why] works after all. */
    fun overcome(mediaId: String, why: Why) = tell(mediaId) { takeBack(why, mediaId) }

    fun about(mediaId: String, facts: Sending.() -> Sending) = tell(mediaId) { about(mediaId, facts) }

    private inline fun tell(mediaId: String, what: SendingRecorder.() -> Unit) {
        tvs.sendings(mediaId)?.what()
    }

    companion object {
        private const val SOUND_START = "audio/init.mp4"
        val AS_IT_IS = Part.Sent(Shape(), Made.AsItIs)

        /** A picture is only left out where there is one. What nobody knows to have one just plays its sound. */
        fun noPicture(item: CastItem): Part =
            if (item.listening && item.picture == Picture.YES) {
                Part.LeftOut(Why(Reason.ONLY_SOUND_WAS_ASKED_FOR))
            } else {
                Part.NotThere
            }

        fun nameOfSound(kind: String?): String? = when (kind) {
            Sounds.AAC -> "AAC"
            Sounds.MP3 -> "MP3"
            Sounds.AC3 -> "Dolby Digital"
            Sounds.E_AC3 -> "Dolby Digital Plus"
            Sounds.DTS, Sounds.DTS_HD -> "DTS"
            Sounds.TRUE_HD -> "Dolby TrueHD"
            else -> kind?.substringAfter('/')?.uppercase()
        }

        fun containerOf(type: String): String =
            (SharedFiles.endingOf(type) ?: type.substringAfter('/')).uppercase()

        fun shapeOf(codecs: String?, height: Int?, container: Container? = null): Shape =
            Shape(VideoCodecFamily.of(codecs)?.name ?: codecs, container?.name, height)
    }
}

private fun Part.unlessSent(): Part = if (this is Part.Sent) Part.Unknown else this
