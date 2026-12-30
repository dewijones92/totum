package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import java.util.concurrent.ConcurrentHashMap

public data class RememberedTv(val id: String, val name: String, val host: String, val port: Int)

/** A TV this phone is paired with. Without a [stay] nobody has said yet whose TV it is, and it stays. */
public class PairedTv(public val secret: String, public val stay: TvStay?) {
    override fun toString(): String = "PairedTv($stay)"
}

/** The two ways to one Totum TV: this phone sends to it, or it plays its own queue from the home server. */
public enum class PlaysFrom { THIS_PHONE, HOME }

/** What this phone notes about a TV beside its secret. [OWED] is kept when the TV is forgotten. */
public enum class TvNote { LET_IN, OWED, LAST_WAY }

/** The TVs this phone is paired with. One whose visit is over is forgotten when it is next looked at. */
public abstract class PairedTvs(private val clock: () -> Long) {
    public abstract val phoneId: String

    public abstract val phoneName: String

    protected abstract fun read(tvId: String): PairedTv?

    protected abstract fun write(tvId: String, tv: PairedTv)

    protected abstract fun places(): List<RememberedTv>

    public abstract fun remember(tv: RememberedTv)

    protected abstract fun erase(tvId: String)

    protected abstract fun note(what: TvNote, tvId: String, said: String?)

    /** What was noted, for each TV it was noted about. */
    protected abstract fun noted(what: TvNote): Map<String, String>

    /** A TV that was let in at the home server still is, so that is owed from now on. */
    public fun forget(tvId: String) {
        if (tvId in noted(TvNote.LET_IN)) owe(tvId)
        note(TvNote.LAST_WAY, tvId, null)
        erase(tvId)
    }

    /** The home server lets the TV in now, by this phone. Nothing that was owed before counts any more. */
    public fun wasLetIn(tvId: String) {
        note(TvNote.OWED, tvId, null)
        note(TvNote.LET_IN, tvId, SAID)
    }

    /** The home server must still be told that this TV is signed out. */
    public fun owe(tvId: String) {
        note(TvNote.LET_IN, tvId, null)
        note(TvNote.OWED, tvId, SAID)
        Diag.log(TAG, "dewidebug the home server is still to be told that the TV $tvId is signed out")
    }

    public fun wasSignedOut(tvId: String): Unit = listOf(TvNote.LET_IN, TvNote.OWED).forEach { note(it, tvId, null) }

    public fun owed(): Set<String> = noted(TvNote.OWED).keys

    public fun lastWay(tvId: String): PlaysFrom? =
        noted(TvNote.LAST_WAY)[tvId]?.let { said -> PlaysFrom.entries.firstOrNull { it.name == said } }

    public fun went(tvId: String, way: PlaysFrom): Unit = note(TvNote.LAST_WAY, tvId, way.name)

    public fun secretFor(tvId: String): String? = known(tvId)?.secret

    public fun stayOf(tvId: String): TvStay? = known(tvId)?.stay

    public fun remembered(): List<RememberedTv> = places().filter { known(it.id) != null }

    public fun keep(tvId: String, secret: String, choice: StayChoice? = null) {
        write(tvId, PairedTv(secret, choice?.from(clock())))
        Diag.log(TAG, "dewidebug this phone is paired with the TV $tvId now [${choice ?: "not asked whose it is"}]")
    }

    public fun answer(tvId: String, choice: StayChoice) {
        val secret = secretFor(tvId) ?: return
        write(tvId, PairedTv(secret, choice.from(clock())))
        Diag.log(TAG, "dewidebug whose TV $tvId is: $choice")
    }

    private fun known(tvId: String): PairedTv? {
        val tv = read(tvId) ?: return null
        val until = (tv.stay as? TvStay.Visit)?.untilMs
        if (until == null || clock() < until) return tv
        Diag.log(TAG, "dewidebug the visit to the TV $tvId is over, so this phone forgets it")
        forget(tvId)
        return null
    }

    private companion object {
        const val TAG = "tv-receiver"
        const val SAID = "yes"
    }
}

public class PairedTvsInMemory(
    override val phoneId: String,
    override val phoneName: String,
    clock: () -> Long = System::currentTimeMillis,
) : PairedTvs(clock) {
    private val tvs = ConcurrentHashMap<String, PairedTv>()
    private val places = ConcurrentHashMap<String, RememberedTv>()
    private val notes = ConcurrentHashMap<Pair<TvNote, String>, String>()

    override fun read(tvId: String): PairedTv? = tvs[tvId]

    override fun write(tvId: String, tv: PairedTv) {
        tvs[tvId] = tv
    }

    override fun erase(tvId: String) {
        tvs.remove(tvId)
        places.remove(tvId)
    }

    override fun note(what: TvNote, tvId: String, said: String?) {
        if (said == null) notes.remove(what to tvId) else notes[what to tvId] = said
    }

    override fun noted(what: TvNote): Map<String, String> =
        notes.filterKeys { it.first == what }.mapKeys { it.key.second }

    override fun places(): List<RememberedTv> = places.values.toList()

    override fun remember(tv: RememberedTv) {
        if (tvs.containsKey(tv.id)) places[tv.id] = tv
    }
}
