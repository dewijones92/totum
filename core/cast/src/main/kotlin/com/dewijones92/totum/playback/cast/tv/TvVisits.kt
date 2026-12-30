package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import java.util.concurrent.ConcurrentHashMap

/** Ends each visit when it is over, and knows when each was last used (ADR 353). */
internal class TvVisits(
    private val memory: TvMemory,
    private val clock: () -> Long,
    private val today: () -> Long,
    private val onOver: (phoneId: String) -> Unit,
) {
    private val lastUse = ConcurrentHashMap<String, Long>()

    @Volatile private var lookedAtMs = 0L

    val isTimeToLook: Boolean get() = clock() - lookedAtMs >= LOOKS_MS

    /** Playing is use, and so is whatever somebody asks for. A phone that is only connected is not. */
    fun sees(session: TvSession, playing: Boolean) {
        if (session.asked.getAndSet(false) || playing) lastUse[session.phoneId] = today()
    }

    /** The phone lets go, so what was seen since the last note is written down now. */
    fun ends(session: TvSession, playing: Boolean) {
        sees(session, playing)
        memory.phones().firstOrNull { it.id == session.phoneId }?.let { note(it, atLeastMs = 1) }
    }

    fun look() {
        lookedAtMs = clock()
        val now = today()
        memory.phones().forEach { phone ->
            val visit = asUsed(phone) ?: return@forEach
            if (visit.isOver(now)) {
                val began = (now - visit.beganMs) / MS_PER_MIN
                val quiet = (now - visit.usedMs) / MS_PER_MIN
                Diag.log(TAG, "dewidebug the visit of ${phone.inLogs} is over [min=$began, quiet=$quiet]")
                lastUse.remove(phone.id)
                onOver(phone.id)
            } else {
                note(phone, NOTES_USE_MS)
            }
        }
    }

    private fun asUsed(phone: PairedPhone): TvVisit? =
        phone.visit?.let { visit -> lastUse[phone.id]?.let(visit::usedAt) ?: visit }

    private fun note(phone: PairedPhone, atLeastMs: Long) {
        val before = phone.visit ?: return
        val visit = asUsed(phone) ?: return
        if (visit.usedMs - before.usedMs >= atLeastMs) memory.renew(phone.id) { it.with(visit) }
    }

    internal companion object {
        private const val TAG = "tv-receiver"
        private const val MS_PER_MIN = 60_000L
        private const val NOTES_USE_MS = 10 * MS_PER_MIN
        const val LOOKS_MS = MS_PER_MIN
    }
}
