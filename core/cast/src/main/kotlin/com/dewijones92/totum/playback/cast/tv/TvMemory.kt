package com.dewijones92.totum.playback.cast.tv

/** A phone this TV knows. Without a [visit] it stays until somebody forgets it. */
public class PairedPhone(
    public val id: String,
    public val name: String,
    public val secret: String,
    public val visit: TvVisit? = null,
    /** With it this phone let the TV play from home. It goes when the phone is forgotten. */
    public val home: HomeKey? = null,
) {
    /** For the log, which outlives a visit: the name is said there only when it pairs or calls. */
    internal val inLogs: String get() = "phone ${id.take(LETTERS_IN_LOGS)}"

    internal val known: KnownPhone get() = KnownPhone(id, name, visit?.stay ?: TvStay.Mine)

    internal fun with(visit: TvVisit?) = PairedPhone(id, name, secret, visit, home)

    internal fun letIn(home: HomeKey?) = PairedPhone(id, name, secret, visit, home)

    /** The phone called. A visit goes on and never begins again by a call; only an answer changes what it is. */
    internal fun called(choice: StayChoice?, nowMs: Long): PairedPhone = when (choice) {
        null -> with(visit?.usedAt(nowMs))
        StayChoice.MINE -> with(null)
        StayChoice.VISIT -> with(visit?.usedAt(nowMs) ?: TvVisit(nowMs))
    }

    override fun toString(): String = "PairedPhone($id, $name, $visit, home=${home != null})"

    private companion object {
        const val LETTERS_IN_LOGS = 8
    }
}

/** The same phone for a screen, without its secret. */
public data class KnownPhone(val id: String, val name: String, val stay: TvStay)

public interface TvMemory {
    public fun phones(): List<PairedPhone>

    public fun keep(phone: PairedPhone)

    /** For a phone that is still known: one that was forgotten meanwhile stays forgotten. */
    public fun renew(phoneId: String, change: (PairedPhone) -> PairedPhone)

    public fun forget(phoneId: String)
}
