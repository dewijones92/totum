package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import java.util.concurrent.ConcurrentHashMap

/** The two ways to one Totum TV: this phone sends to it, or it plays its own queue from the home server. */
public enum class PlaysFrom { THIS_PHONE, HOME }

/** What this phone notes about a TV beside its secret. [OWED] is kept when the TV is forgotten. */
public enum class TvNote { LET_IN, OWED, LAST_WAY }

/** What this phone knows about a TV and the home server (ADR 332): let in or not, and the way taken last. */
public abstract class TvNotes {
    /** Something is owed that was not owed before. */
    @Volatile
    public var onOwed: () -> Unit = {}

    protected abstract fun note(what: TvNote, tvId: String, said: String?)

    /** What was noted, for each TV it was noted about. */
    protected abstract fun noted(what: TvNote): Map<String, String>

    /** A TV that was let in at the home server still is, so that is owed from now on. */
    internal fun isForgotten(tvId: String) {
        if (tvId in noted(TvNote.LET_IN)) owe(tvId)
        note(TvNote.LAST_WAY, tvId, null)
    }

    /** The home server lets the TV in now, by this phone. Nothing that was owed before counts any more. */
    public fun wasLetIn(tvId: String) {
        note(TvNote.OWED, tvId, null)
        note(TvNote.LET_IN, tvId, SAID)
    }

    /** The home server must still be told that this TV is signed out. */
    public fun owe(tvId: String) {
        val isNew = tvId !in owed()
        note(TvNote.LET_IN, tvId, null)
        note(TvNote.OWED, tvId, SAID)
        if (!isNew) return
        Diag.log(TAG, "dewidebug the home server is still to be told that the TV $tvId is signed out")
        onOwed()
    }

    /** What is known of a TV and the home server: let in, owed a sign-out, or neither. */
    public fun standingOf(tvId: String): TvNote? =
        listOf(TvNote.OWED, TvNote.LET_IN).firstOrNull { tvId in noted(it) }

    /** Puts back what [standingOf] said before a try that changed nothing at the home server. */
    public fun stands(tvId: String, standing: TvNote?): Unit =
        listOf(TvNote.OWED, TvNote.LET_IN).forEach { what -> note(what, tvId, if (what == standing) SAID else null) }

    public fun wasSignedOut(tvId: String): Unit = listOf(TvNote.LET_IN, TvNote.OWED).forEach { note(it, tvId, null) }

    public fun owed(): Set<String> = noted(TvNote.OWED).keys

    public fun lastWay(tvId: String): PlaysFrom? =
        noted(TvNote.LAST_WAY)[tvId]?.let { said -> PlaysFrom.entries.firstOrNull { it.name == said } }

    public fun went(tvId: String, way: PlaysFrom): Unit = note(TvNote.LAST_WAY, tvId, way.name)

    private companion object {
        const val TAG = "tv-receiver"
        const val SAID = "yes"
    }
}

internal class TvNotesInMemory : TvNotes() {
    private val notes = ConcurrentHashMap<Pair<TvNote, String>, String>()

    override fun note(what: TvNote, tvId: String, said: String?) {
        if (said == null) notes.remove(what to tvId) else notes[what to tvId] = said
    }

    override fun noted(what: TvNote): Map<String, String> =
        notes.filterKeys { it.first == what }.mapKeys { it.key.second }
}
