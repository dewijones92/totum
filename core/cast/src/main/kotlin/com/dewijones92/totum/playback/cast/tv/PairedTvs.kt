package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import java.util.concurrent.ConcurrentHashMap

public data class RememberedTv(val id: String, val name: String, val host: String, val port: Int)

/** A TV this phone is paired with. Without a [stay] nobody has said yet whose TV it is, and it stays. */
public class PairedTv(public val secret: String, public val stay: TvStay?) {
    override fun toString(): String = "PairedTv($stay)"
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
