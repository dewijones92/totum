package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.cli.serve.KaraokeHidden
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.picture
import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.SendingText
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.Unseen
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.failure
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.cast.SendingRecorder

/**
 * What a phone shows about an item on this target. The deck tells what every kind of target has in common. A player
 * that knows more, such as the stream server's, tells it to the same [recorder], under a name of its own for the item.
 */
internal class DeckSending(label: String, private val kind: TargetKind, clock: () -> Long) {

    @Volatile private var told: List<Sending> = emptyList()

    @Volatile private var itemId: String? = null

    val recorder = SendingRecorder(Receiver(label, kind.way), now = clock, from = ComesFrom.PI) { told = it }

    /** The name under which the item is told: the player's own, once it has given it one. */
    private val name: String? get() = told.lastOrNull()?.itemId

    fun calledNow(label: String) = recorder.receiver { it.copy(name = label) }

    fun connects() = recorder.going(StepKind.CONNECTED)

    fun connected(reached: Boolean) {
        if (reached) {
            recorder.done(StepKind.FOUND)
            recorder.done(StepKind.CONNECTED)
        } else {
            recorder.failed(StepKind.CONNECTED, Why(Reason.NO_ANSWER))
        }
    }

    /** Tells that [item] is asked for, and then whether the device took it. */
    fun sends(item: PlayableItem, request: PlayRequest, play: (PlayRequest) -> Unit) {
        begins(item, request.picture, request.sound)
        asking { play(request) }
        taken()
    }

    /** The item that is on goes out once more, another way. [again] gives null where there is no other way. */
    fun sendsAgain(again: () -> String?): String? = asking(again)?.also { taken() }

    private fun <T> asking(play: () -> T): T = runCatching(play).onFailure { refusal ->
        name?.let { recorder.failed(StepKind.ASKED_TO_PLAY, Why(Reason.REFUSED, refusal.message ?: "no reason"), it) }
    }.getOrThrow()

    private fun begins(item: PlayableItem, withPicture: Boolean, sound: SoundSettings) {
        end()
        val id = item.item.id.value
        itemId = id
        recorder.begin(id)
        recorder.about(id) { copy(picture = kind.pictureOf(item, withPicture), sound = soundWith(sound)) }
        recorder.going(StepKind.ASKED_TO_PLAY, id)
    }

    /** The device took it. Where the player told nothing of its own, the device got the item as it is. */
    private fun taken() {
        val id = name ?: return
        if (id == itemId) {
            recorder.notNeeded(StepKind.MADE_READY, id)
            recorder.cannotSee(StepKind.FETCHES_SOUND, Unseen.THE_DEVICE_DOES_NOT_SAY, id)
            if (told.last().picture is Part.Sent) {
                recorder.cannotSee(StepKind.FETCHES_PICTURE, Unseen.THE_DEVICE_DOES_NOT_SAY, id)
            } else {
                recorder.notNeeded(StepKind.FETCHES_PICTURE, id)
            }
        }
        recorder.done(StepKind.ASKED_TO_PLAY, id)
        recorder.going(StepKind.PLAYING, id)
    }

    fun plays() {
        name?.let { recorder.done(StepKind.PLAYING, it) }
    }

    fun failed(said: String?) {
        val words = said?.let(KaraokeHidden::hide)
        val why = if (words == null) Why(Reason.STOPPED_WITH_AN_ERROR) else Why(Reason.STOPPED_WITH_AN_ERROR, words)
        name?.let { recorder.failed(StepKind.PLAYING, why, it) }
    }

    /** While the deck [waitsAtAFailure], what failed stays to be read. Anything else is over when the deck stops. */
    fun end(waitsAtAFailure: Boolean = false) {
        if (waitsAtAFailure && now()?.failure != null) return
        itemId = null
        told.mapNotNull { it.itemId }.forEach(recorder::forget)
    }

    /** With the item's id as a phone knows it. */
    fun now(): Sending? {
        val id = itemId ?: return null
        return told.lastOrNull()?.takeIf { it.itemId != null }?.copy(itemId = id)
    }

    /** Null when it is about another item than the one the queue is [at]. */
    fun text(at: String?): String? = now()?.takeIf { it.itemId == at }?.let(SendingText::write)
}

private fun TargetKind.pictureOf(item: PlayableItem, withPicture: Boolean): Part = when {
    withPicture -> Part.Sent(Shape(), Made.AsItIs)
    item.picture != Picture.YES -> Part.NotThere
    hasPicture -> Part.LeftOut(Why(Reason.ONLY_SOUND_WAS_ASKED_FOR))
    else -> Part.LeftOut(Why(Reason.PLAYS_SOUND_ONLY))
}

private fun soundWith(sound: SoundSettings): Part = when {
    sound.boost != VolumeBoost.OFF ->
        Part.Sent(Shape(), Made.Converted(Shape(), Why(Reason.BOOST_IS_ON)))
    sound.skipSilence ->
        Part.Sent(Shape(), Made.Converted(Shape(), Why(Reason.SILENCE_SKIPPING_IS_ON)))
    else -> Part.Sent(Shape(), Made.AsItIs)
}

/** For a TV its control says it, for one TV can be reached in more than one way. */
private val TargetKind.way: SendWay
    get() = when (this) {
        TargetKind.SPEAKER -> SendWay.SPEAKER
        TargetKind.BROWSER -> SendWay.BROWSER
        TargetKind.CHROMECAST -> SendWay.CHROMECAST
        TargetKind.TV, TargetKind.PHONE, TargetKind.OWN_DEVICE -> SendWay.UNKNOWN
    }
