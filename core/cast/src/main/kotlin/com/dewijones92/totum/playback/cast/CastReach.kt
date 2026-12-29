package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.CastProblem

public class CastReach(
    private val tvs: CastTvPort,
    private val now: () -> Long = System::currentTimeMillis,
    private val later: (Long, () -> Unit) -> Unit = castLater("cast-reach"),
    private val vpnInTheWay: () -> Boolean = { false },
) {

    private val facts = SendingFacts(tvs)

    @Volatile private var lastRequestAt = Long.MIN_VALUE

    @Volatile private var warned = false

    /** Items handed over that no receiver has asked for since. */
    private val notAskedFor = mutableSetOf<String>()

    /** Made ready while another one plays, each with its token. The TV is not to ask for them yet. */
    private val early = HashMap<String, String?>()

    public fun noAddress(): Unit = tvs.problem(CastProblem.NO_ADDRESS)

    @Synchronized
    public fun comesLater(mediaId: String) {
        early[mediaId] = null
    }

    @Synchronized
    public fun goes(mediaId: String) {
        early.remove(mediaId)?.let { handedOver(mediaId, it) }
    }

    @Synchronized
    public fun letGo(mediaId: String) {
        early.remove(mediaId)
    }

    @Synchronized
    public fun handedOver(mediaId: String, token: String) {
        if (mediaId in early) {
            early[mediaId] = token
            return
        }
        val handedAt = now()
        notAskedFor += mediaId
        if (vpnInTheWay()) {
            warned = true
            Diag.warn(
                "cast",
                "$mediaId: a VPN carries the home network, so the strip says so before the TV is waited on"
            )
            tvs.problem(CastProblem.VPN_IN_THE_WAY)
            facts.cannotFetch(mediaId, Why(Reason.VPN_IN_THE_WAY))
        }
        later(WAIT_MS) { check(mediaId, token, handedAt) }
    }

    @Synchronized
    public fun reached(mediaId: String, from: String) {
        val previous = lastRequestAt
        lastRequestAt = now()
        if (notAskedFor.remove(mediaId) || previous == Long.MIN_VALUE || warned) {
            Diag.log("cast", "$mediaId: the TV ($from) is fetching from the phone")
        }
        if (warned || previous == Long.MIN_VALUE) tvs.problem(null)
        if (warned) facts.overcome(mediaId, Why(Reason.VPN_IN_THE_WAY))
        warned = false
    }

    @Synchronized
    public fun clear() {
        lastRequestAt = Long.MIN_VALUE
        warned = false
        notAskedFor.clear()
        early.clear()
    }

    @Synchronized
    private fun check(mediaId: String, token: String, handedAt: Long) {
        if (lastRequestAt >= handedAt) return
        warned = true
        Diag.warn(
            "cast",
            "$mediaId: the TV has asked the phone for nothing in ${WAIT_MS / MS_PER_S}s since token " +
                "${token.take(TOKEN_SHOWN)} was handed over; it cannot reach this address, or is not trying",
        )
        if (vpnInTheWay()) {
            tvs.problem(CastProblem.VPN_IN_THE_WAY)
            facts.cannotFetch(mediaId, Why(Reason.VPN_IN_THE_WAY))
        } else {
            tvs.problem(CastProblem.TV_NOT_FETCHING)
            facts.asksForNothing(mediaId)
        }
    }

    private companion object {
        const val WAIT_MS = 12_000L
        const val MS_PER_S = 1_000L
        const val TOKEN_SHOWN = 6
    }
}
