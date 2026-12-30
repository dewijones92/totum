package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import java.util.concurrent.ConcurrentHashMap

public data class RememberedTv(val id: String, val name: String, val host: String, val port: Int)

/**
 * A TV this phone is paired with. The [stay] is what the TV has heard. Without one it stays. What a person [said] about
 * it since is on its way, and goes with every call until the TV answers one: before that no visit has begun.
 */
public class PairedTv(
    public val secret: String,
    public val stay: TvStay?,
    public val said: StayChoice? = null,
) {
    override fun toString(): String = "PairedTv($stay, said=$said)"
}

/** The TVs this phone is paired with. One whose visit is over is forgotten when it is next looked at. */
public abstract class PairedTvs(private val clock: () -> Long) {
    public abstract val phoneId: String

    public abstract val phoneName: String

    protected abstract fun read(tvId: String): PairedTv?

    protected abstract fun write(tvId: String, tv: PairedTv)

    protected abstract fun places(): List<RememberedTv>

    public abstract fun remember(tv: RememberedTv)

    protected abstract fun erase(tvId: String)

    /** What is kept about a TV when it is forgotten, too. */
    public abstract val notes: TvNotes

    public fun forget(tvId: String) {
        notes.isForgotten(tvId)
        erase(tvId)
    }

    public fun secretFor(tvId: String): String? = known(tvId)?.secret

    /** As the TV knows it. */
    public fun stayOf(tvId: String): TvStay? = known(tvId)?.stay

    /** As a person said it last, whether the TV has heard it or not. Null when nobody was asked or answered. */
    public fun choiceFor(tvId: String): StayChoice? = known(tvId)?.let { it.said ?: it.stay?.choice }

    public fun remembered(): List<RememberedTv> = places().filter { known(it.id) != null }

    public fun keep(tvId: String, secret: String, choice: StayChoice? = null) {
        write(tvId, PairedTv(secret, choice?.from(clock())))
        Diag.log(TAG, "dewidebug this phone is paired with the TV $tvId now [${choice ?: "not asked whose it is"}]")
    }

    public fun answer(tvId: String, choice: StayChoice) {
        val tv = known(tvId) ?: return
        write(tvId, PairedTv(tv.secret, tv.stay, said = choice))
        Diag.log(TAG, "dewidebug whose TV $tvId is: $choice; the TV hears it with the next call")
    }

    /** The TV answered a call that told it [choice]. A visit begins there and then, so here too. */
    internal fun heard(tvId: String, choice: StayChoice?) {
        val tv = known(tvId)?.takeIf { choice != null && it.said == choice } ?: return
        val stay = tv.stay?.takeIf { it.choice == choice } ?: choice?.from(clock())
        write(tvId, PairedTv(tv.secret, stay))
        Diag.log(TAG, "dewidebug the TV $tvId has heard whose it is: $choice")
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
    }
}

public class PairedTvsInMemory(
    override val phoneId: String,
    override val phoneName: String,
    clock: () -> Long = System::currentTimeMillis,
) : PairedTvs(clock) {
    private val tvs = ConcurrentHashMap<String, PairedTv>()
    private val places = ConcurrentHashMap<String, RememberedTv>()
    override val notes: TvNotes = TvNotesInMemory()

    override fun read(tvId: String): PairedTv? = tvs[tvId]

    override fun write(tvId: String, tv: PairedTv) {
        tvs[tvId] = tv
    }

    override fun erase(tvId: String) {
        tvs.remove(tvId)
        places.remove(tvId)
    }

    override fun places(): List<RememberedTv> = places.values.toList()

    override fun remember(tv: RememberedTv) {
        if (tvs.containsKey(tv.id)) places[tv.id] = tv
    }
}
