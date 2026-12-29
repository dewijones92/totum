package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.SpeechGate
import com.dewijones92.totum.playback.VolumeBoost
import java.util.concurrent.ConcurrentHashMap

/** All that was chosen for the sound at the moment when a device was given some of it. */
internal data class SoundMade(val settings: SoundSettings, val gate: SpeechGate) {

    /** Null when it sounds the same. Without the boost nobody listens for speech. */
    fun changedTo(now: SoundMade): SoundChange? {
        val boost = settings.boost != now.settings.boost
        val gate = gate != now.gate && now.settings.boost != VolumeBoost.OFF
        return SoundChange(boost).takeIf { boost || gate }
    }
}

/** Which of the choices that have a control of their own are among the changed ones. */
internal data class SoundChange(val boost: Boolean)

/** What the device that plays has in hand of the sound of an item. */
internal sealed interface SoundHeld {

    /** [made] is null until it asks for a piece. That one is made as it is wanted then, so nothing is old yet. */
    data class MadeHere(val made: SoundMade?) : SoundHeld

    /** The home server makes the pieces, as it was asked for when the address was opened. */
    data class MadeAtHome(val made: SoundMade) : SoundHeld

    /** The original, or a stream that is only passed on. */
    data object AsItIs : SoundHeld
}

internal interface HeldSounds {
    fun of(mediaId: String): SoundHeld
    fun wantedNow(): SoundMade

    /** Nothing made before this is given out after it. */
    fun renew(mediaId: String)

    /** The item is about to be sent again only because of its sound. */
    fun sameAgain(mediaId: String)
}

/** Keeps what the pieces were made with, for every device that this phone sends to. */
internal class SoundsHeld(
    private val server: CastStreamServer,
    private val wanted: () -> SoundMade,
) : HeldSounds, FirstSound {

    private val here = ConcurrentHashMap<String, SoundMade>()
    private val atHome = ConcurrentHashMap<String, SoundMade>()

    @Volatile
    var onNewPieceGiven: (mediaId: String) -> Unit = {}

    override fun asked(mediaId: String) {
        val now = wanted()
        here[mediaId] = now
        Diag.log("cast", "dewidebug $mediaId: the first piece of its sound is asked for, made with $now")
    }

    override fun given(mediaId: String) = onNewPieceGiven(mediaId)

    fun madeAtHome(mediaId: String) {
        atHome[mediaId] = wanted()
    }

    fun madeHere(mediaId: String) {
        atHome.remove(mediaId)
    }

    override fun of(mediaId: String): SoundHeld {
        atHome[mediaId]?.let { return SoundHeld.MadeAtHome(it) }
        val gave = server.gaveSoundOf(mediaId) ?: return SoundHeld.AsItIs
        return SoundHeld.MadeHere(here[mediaId].takeIf { gave })
    }

    override fun wantedNow(): SoundMade = wanted()

    override fun renew(mediaId: String) = server.renewSound(mediaId)

    override fun sameAgain(mediaId: String) = server.sameAgain(mediaId)

    fun forgetAll() {
        here.clear()
        atHome.clear()
    }
}
