package com.dewijones92.totum.playback.cast.tv

/** A phone this TV knows. Without a [visit] it stays until somebody forgets it. */
public class PairedPhone(
    public val id: String,
    public val name: String,
    public val secret: String,
    public val visit: TvVisit? = null,
) {
    internal val known: KnownPhone get() = KnownPhone(id, name, visit?.stay ?: TvStay.Mine)

    internal fun with(visit: TvVisit?) = PairedPhone(id, name, secret, visit)

    /** The phone called. A visit goes on and never begins again by a call; only an answer changes what it is. */
    internal fun called(choice: StayChoice?, nowMs: Long): PairedPhone = when (choice) {
        null -> with(visit?.usedAt(nowMs))
        StayChoice.MINE -> with(null)
        StayChoice.VISIT -> with(visit?.usedAt(nowMs) ?: TvVisit(nowMs))
    }

    override fun toString(): String = "PairedPhone($id, $name, $visit)"
}

/** The same phone for a screen, without its secret. */
public data class KnownPhone(val id: String, val name: String, val stay: TvStay)

public interface TvMemory {
    public fun phones(): List<PairedPhone>

    public fun keep(phone: PairedPhone)

    /** For a phone that is still known: one that was forgotten meanwhile stays forgotten. */
    public fun renew(phone: PairedPhone)

    public fun forget(phoneId: String)
}
