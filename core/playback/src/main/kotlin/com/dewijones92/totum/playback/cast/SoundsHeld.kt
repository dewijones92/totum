package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.SilenceMode
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.SpeechGate
import com.dewijones92.totum.playback.VolumeBoost
import java.util.concurrent.ConcurrentHashMap

/** All that was chosen for the sound at the moment when a device was given some of it. */
internal data class SoundMade(
    val settings: SoundSettings,
    val gate: SpeechGate,
    val silenceMode: SilenceMode = SilenceMode.DEFAULT,
) {

    /** Null when it sounds the same. Without the boost nobody listens for speech, and what is not cut has no mode. */
    fun changedTo(now: SoundMade): SoundChange? {
        val boost = settings.boost != now.settings.boost
        val gate = gate != now.gate && now.settings.boost != VolumeBoost.OFF
        val cuts = settings.skipSilence != now.settings.skipSilence
        val silences = cuts || now.settings.skipSilence && silenceMode != now.silenceMode
        return SoundChange(boost, silences).takeIf { boost || gate || silences }
    }

    /** [cuts] is null where silences are never cut. */
    fun withSilencesCut(cuts: Boolean?): SoundMade = copy(settings = settings.copy(skipSilence = cuts == true))
}

/** Which of the choices that have a control of their own are among the changed ones. */
internal data class SoundChange(val boost: Boolean, val silences: Boolean = false)

/** Skip silences as it is switched for one item. A song or a book has a choice of its own, whatever is saved. */
internal class SilencesChosen {

    @Volatile
    private var chosen: Pair<String?, Boolean>? = null

    /** Null for another item than the last one it was switched for: that one was made with its own choice. */
    fun of(mediaId: String): Boolean? = chosen?.takeIf { it.first == mediaId }?.second

    /** Whether that is news. */
    fun choose(mediaId: String?, skips: Boolean): Boolean {
        val before = chosen
        chosen = mediaId to skips
        return before != chosen
    }
}

/** What the device that plays has in hand of the sound of an item. */
internal sealed interface SoundHeld {

    /** Until it asks for a piece, [made] is how that one will be made: as is wanted then, but cut or not as it is. */
    data class MadeHere(val made: SoundMade) : SoundHeld

    /** The home server makes the pieces, as it was asked for when the address was opened. */
    data class MadeAtHome(val made: SoundMade) : SoundHeld

    /** The original, or a stream that is only passed on. */
    data object AsItIs : SoundHeld
}

internal interface HeldSounds {
    fun of(mediaId: String): SoundHeld
    fun wantedNow(mediaId: String): SoundMade

    /** Nothing made before this is given out after it. */
    fun renew(mediaId: String)

    /** The item is about to be sent again only because of its sound. */
    fun sameAgain(mediaId: String)
}

/** Keeps what the pieces were made with, for every device that this phone sends to. */
internal class SoundsHeld(
    private val server: CastStreamServer,
    private val silences: SilencesChosen,
    private val wanted: () -> SoundMade,
) : HeldSounds, FirstSound {

    private val here = ConcurrentHashMap<String, SoundMade>()
    private val atHome = ConcurrentHashMap<String, SoundMade>()

    @Volatile
    var onNewPieceGiven: (mediaId: String) -> Unit = {}

    override fun asked(mediaId: String) {
        val now = asItIsCut(mediaId)
        here[mediaId] = now
        Diag.log("cast", "dewidebug $mediaId: the first piece of its sound is asked for, made with $now")
    }

    override fun given(mediaId: String) = onNewPieceGiven(mediaId)

    fun madeAtHome(mediaId: String) {
        atHome[mediaId] = wanted().withSilencesCut(null)
    }

    fun madeHere(mediaId: String) {
        atHome.remove(mediaId)
    }

    override fun of(mediaId: String): SoundHeld {
        atHome[mediaId]?.let { return SoundHeld.MadeAtHome(it) }
        val given = server.soundOf(mediaId) ?: return SoundHeld.AsItIs
        return SoundHeld.MadeHere(here[mediaId]?.takeIf { given.isAskedFor } ?: asItIsCut(mediaId))
    }

    override fun wantedNow(mediaId: String): SoundMade =
        wanted().withSilencesCut(server.soundOf(mediaId)?.cuts?.let { silences.of(mediaId) ?: it })

    /** Whether silences are cut is settled when the item is sent, and all the rest when a piece is made. */
    private fun asItIsCut(mediaId: String): SoundMade = wanted().withSilencesCut(server.soundOf(mediaId)?.cuts)

    override fun renew(mediaId: String) = server.renewSound(mediaId)

    override fun sameAgain(mediaId: String) = server.sameAgain(mediaId)

    fun forgetAll() {
        here.clear()
        atHome.clear()
    }
}
