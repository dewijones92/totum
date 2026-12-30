package com.dewijones92.totum.playback.cast

import android.os.SystemClock
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.CaptionsChosen
import com.dewijones92.totum.playback.SilenceMode
import com.dewijones92.totum.playback.SoundSettings
import java.util.concurrent.ConcurrentHashMap

/** All that was chosen and that is worked into what a device is sent, at the moment when it was given some of it. */
internal data class MadeWith(
    val settings: SoundSettings,
    val silenceMode: SilenceMode = SilenceMode.DEFAULT,
    /** Which of its captions is shown. */
    val caption: Int? = null,
) {

    /** Null when it is the same there. What is not cut has no mode. */
    fun changedTo(now: MadeWith): WhatChanged? {
        val boost = settings.boost != now.settings.boost
        val cuts = settings.skipSilence != now.settings.skipSilence
        val silences = cuts || now.settings.skipSilence && silenceMode != now.silenceMode
        val captions = caption != now.caption
        return WhatChanged(boost, silences, captions).takeIf { boost || silences || captions }
    }

    /** [cuts] is null where silences are never cut. */
    fun withSilencesCut(cuts: Boolean?): MadeWith = copy(settings = settings.copy(skipSilence = cuts == true))
}

/** Which of the choices that have a control of their own are among the changed ones. */
internal data class WhatChanged(val boost: Boolean, val silences: Boolean = false, val captions: Boolean = false)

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

/** What the device that plays has in hand of an item. */
internal sealed interface Held {

    /** Until it asks for a piece, [made] is how that one will be made: as is wanted then, but cut or not as it is. */
    data class MadeHere(val made: MadeWith) : Held

    /** The home server makes the pieces, as it was asked for when the address was opened. */
    data class MadeAtHome(val made: MadeWith) : Held

    /** The original, or a stream that is only passed on. Nothing is worked into it but captions beside a film. */
    data class AsItIs(val caption: Int? = null) : Held

    /** It starts afresh and is not opened yet. What the device had of it at another time says nothing about it. */
    data object NotYet : Held
}

internal interface WhatIsHeld {
    fun of(mediaId: String): Held
    fun wantedNow(mediaId: String): MadeWith

    /** Nothing made before this is given out after it. */
    fun renew(mediaId: String)

    /** The item is about to be sent again only because of a choice. */
    fun sameAgain(mediaId: String)
}

/** Keeps what was chosen when a device was sent something, for every device that this phone sends to. */
internal class HeldThere(
    private val sent: WhatWasSent,
    private val silences: SilencesChosen,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val wanted: () -> MadeWith,
) : WhatIsHeld, FirstSound {

    private val here = ConcurrentHashMap<String, MadeWith>()
    private val atHome = ConcurrentHashMap<String, MadeWith>()
    private val notYet: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    var onNewPieceGiven: (mediaId: String) -> Unit = {}

    /** For the devices that are not told of captions while they play. */
    @Volatile
    private var captions = CaptionsChosen(null, Long.MIN_VALUE)

    /** Where no captions are seen, others are no reason to send anything. */
    @Volatile
    var captionsAreSeen = true

    var onChosen: (why: String) -> Unit = {}

    fun chooseCaptions(language: String?) {
        val before = synchronized(this) { captions.also { captions = CaptionsChosen(language, now()) } }
        if (language != before.language) onChosen("captions are ${language ?: "off"} now")
    }

    /** [itsOwn] is what an item brings. The newer word counts: an item can be made long before it is sent. */
    @Synchronized
    fun captionsFor(itsOwn: CaptionsChosen?): String? {
        if (itsOwn != null && itsOwn.atMs > captions.atMs) captions = itsOwn
        return captions.language.takeIf { captionsAreSeen }
    }

    override fun asked(mediaId: String) {
        val now = asItWasSent(mediaId)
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

    fun startsAfresh(mediaId: String) {
        notYet.add(mediaId)
    }

    fun opened(mediaId: String) {
        notYet.remove(mediaId)
    }

    override fun of(mediaId: String): Held {
        if (mediaId in notYet) return Held.NotYet
        atHome[mediaId]?.let { return Held.MadeAtHome(it) }
        val given = sent.soundOf(mediaId) ?: return Held.AsItIs(sent.captionsOf(mediaId)?.shown)
        return Held.MadeHere(here[mediaId]?.takeIf { given.isAskedFor } ?: asItWasSent(mediaId))
    }

    override fun wantedNow(mediaId: String): MadeWith =
        wanted().withSilencesCut(sent.soundOf(mediaId)?.cuts?.let { silences.of(mediaId) ?: it })
            .copy(caption = sent.captionsOf(mediaId)?.let(::captionWanted))

    private fun captionWanted(given: CaptionsGiven): Int? =
        if (captionsAreSeen) given.shownFor(captions.language) else given.shown

    /** Silences and captions are settled when the item is sent, and all the rest when a piece is made. */
    private fun asItWasSent(mediaId: String): MadeWith = wanted().withSilencesCut(sent.soundOf(mediaId)?.cuts)
        .copy(caption = sent.captionsOf(mediaId)?.shown)

    override fun renew(mediaId: String) = sent.renewSound(mediaId)

    override fun sameAgain(mediaId: String) = sent.sameAgain(mediaId)

    fun forgetAll() {
        here.clear()
        atHome.clear()
        notYet.clear()
    }
}
