package com.dewijones92.totum.playback.cast.tv

/**
 * This TV's own line to the home server, beside the session of a phone (ADR 332). It is there as long as a phone that
 * is known here has let the TV in, and it goes with that phone.
 */
internal class TvHomeLine(
    private val memory: TvMemory,
    private val facts: () -> TvFacts,
    private val clock: () -> Long,
    private val floor: TvFloor,
    private val timings: TvTimings = TvTimings.HOME,
    onPlays: (isTaken: Boolean) -> Unit,
    private val onChange: () -> Unit,
) {
    private val seat = floor.seat(isHome = true, onTakes = onPlays)

    @Volatile private var session: TvSession? = null

    private var leaving: TvSession? = null

    @Volatile private var isOpen = false

    @Volatile private var saidNo = false

    val holds: Boolean get() = seat.holds

    val isPlaying: Boolean get() = seat.isPlaying

    val inFront: TvSession? get() = session?.takeIf { it.loaded != null && seat.holds }

    val standing: TvAtHome
        get() {
            val now = session
            return when {
                now != null -> if (now.inTouch) TvAtHome.IN_TOUCH else TvAtHome.OUT_OF_TOUCH
                saidNo -> TvAtHome.NO_LONGER_LET_IN
                else -> TvAtHome.NOT_LET_IN
            }
        }

    fun tellsUse(to: (session: TvSession, playing: Boolean) -> Unit) {
        session?.let { to(it, seat.isPlaying) }
    }

    fun reportSoon() {
        session?.takeIf { it.loaded != null }?.reportSoon()
    }

    fun open() {
        isOpen = true
        settle()
    }

    fun close() {
        isOpen = false
        settle()
    }

    fun letIn(phone: PairedPhone, key: HomeKey): Unit = synchronized(floor.lock) {
        memory.phones().filter { it.home != null }.forEach { old -> memory.renew(old.id) { it.letIn(null) } }
        memory.renew(phone.id) { it.letIn(key) }
        saidNo = false
        settle()
        onChange()
    }

    /** Ends the line when its phone was forgotten, and begins the one that is meant to be there. */
    fun settle(): Unit = synchronized(floor.lock) {
        if (memory.phones().isEmpty()) saidNo = false
        val phone = if (isOpen) memory.phones().firstOrNull { it.home != null } else null
        val key = phone?.home
        val before = session
        if (before?.homeKey?.opensTheSameAs(key) == true && before.phoneId == phone?.id) return
        session = null
        leaving = before ?: leaving
        before?.leave()
        if (phone == null || key == null) return
        session = TvSession(
            line = TvLine(HomeWay(key, phone.id, facts().id), facts(), seat::canPlay),
            player = seat,
            timings = timings,
            clock = clock,
            onChange = onChange,
            onOver = ::isOver,
        ).also { it.start(after = leaving) }
    }

    private fun isOver(ended: TvSession, why: TvOver): Unit = synchronized(floor.lock) {
        val isThisOne = session === ended
        if (isThisOne || session == null) seat.stop()
        if (!isThisOne) return
        session = null
        leaving = ended
        if (why == TvOver.SENT_AWAY) {
            saidNo = true
            memory.renew(ended.phoneId) { it.letIn(null) }
        }
        settle()
        onChange()
    }
}
