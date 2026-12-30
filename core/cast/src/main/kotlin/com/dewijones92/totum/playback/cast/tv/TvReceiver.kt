package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.tv.dlna.NobodyElse
import com.dewijones92.totum.playback.cast.tv.dlna.OtherApps
import com.dewijones92.totum.playback.cast.tv.dlna.Sender
import com.dewijones92.totum.playback.cast.tv.dlna.SenderMemory

public sealed interface TvFace {
    public data class Waiting(
        val name: String,
        val phones: List<KnownPhone> = emptyList(),
        val lost: String? = null,
        val home: TvAtHome = TvAtHome.NOT_LET_IN,
    ) : TvFace

    public data class Pairing(val shown: TvPairingShown) : TvFace

    public data class Asking(val sender: Sender) : TvFace

    public data class Ready(
        val phone: String,
        val coming: Boolean = false,
        val from: TvFrom = TvFrom.PHONE,
    ) : TvFace

    public data class Playing(
        val phone: String,
        val title: String,
        val by: String?,
        val now: TvPlayerNow,
        val coming: Boolean = false,
        val from: TvFrom = TvFrom.PHONE,
    ) : TvFace
}

public enum class TvFrom { PHONE, HOME, ANOTHER_APP }

/** Whether this TV can be played on from home, with no phone there (ADR 332). */
public enum class TvAtHome { NOT_LET_IN, IN_TOUCH, OUT_OF_TOUCH, NO_LONGER_LET_IN }

public enum class TvKey { PLAY_PAUSE, PLAY, PAUSE, BACK, FORWARD, PREVIOUS, NEXT }

public class TvReceiver(
    private val memory: TvMemory,
    private val facts: () -> TvFacts,
    private val player: TvPlayer,
    private val timings: TvTimings = TvTimings(),
    private val homeTimings: TvTimings = TvTimings.HOME,
    private val clock: () -> Long = { System.nanoTime() / NANOS_PER_MS },
    private val today: () -> Long = System::currentTimeMillis,
    newPin: () -> String = TvPairing::randomPin,
    private val onScreen: () -> Boolean = { true },
    senders: SenderMemory = NobodyElse,
    private val onFace: (TvFace) -> Unit,
) {
    @Volatile private var session: TvSession? = null

    @Volatile private var pairingShown: TvPairingShown? = null

    @Volatile private var lost: String? = null

    private var lookedAtMs = 0L

    private val drawing = Any()
    private val floor = TvFloor(player, lock = this)
    private val home: TvHomeLine = TvHomeLine(
        memory = memory,
        facts = facts,
        clock = clock,
        floor = floor,
        timings = homeTimings,
        onPlays = {
            synchronized(this) {
                Diag.log(TAG, "dewidebug what plays comes from home now [a phone was here=${session != null}]")
                others.aPhoneComes()
                pairing.cancel()
                session?.leave()
            }
            draw()
        },
        onChange = ::draw,
    )

    public val others: OtherApps = OtherApps(senders, floor.forOthers(), clock, ::unlessSomebodyIsHere, ::draw)

    /** The one that a person at the TV sees and steers. */
    private val inFront: TvSession?
        get() = session?.takeIf { it.loaded != null } ?: home.inFront ?: session

    private val pairing: TvPairing = TvPairing(
        tvId = { facts().id },
        memory = memory,
        clock = clock,
        whyNotNow = {
            when {
                session?.loaded != null || home.isPlaying || others.isPlaying -> TvRefusal.BUSY
                !onScreen() -> TvRefusal.NOT_ON_SCREEN
                else -> null
            }
        },
        newPin = newPin,
        onShown = {
            pairingShown = it
            draw()
        },
    )

    private val port = TvPort(
        about = { facts().let { TvAbout(it.id, it.name, TvWire.VERSION, TvWire.OLDEST_UNDERSTOOD, home = true) } },
        pairing = pairing,
        memory = memory,
        clock = clock,
        today = today,
        onLetIn = home::letIn,
        onInvited = ::invited,
    )

    private val server = CastHttpServer(handle = port::reply, ownPageOnly = { true }, door = TvDoor(clock = clock))

    public fun start(preferredPort: Int = TvWire.PORT): Int {
        player.onChange = {
            session?.reportSoon()
            home.reportSoon()
            others.onHeard()
            draw()
        }
        endVisits()
        home.open()
        val bound = server.start(preferredPort)
        Diag.log(TAG, "dewidebug this TV waits for a phone on port $bound [paired phones=${memory.phones().size}]")
        draw()
        return bound
    }

    public fun stop() {
        server.stop()
        pairing.cancel()
        session?.leave()
        home.close()
        others.letGo()
    }

    public fun leave(): Boolean {
        if (pairing.cancel()) return true
        val current = inFront ?: return others.leave()
        current.leave()
        return true
    }

    public fun forgetEverything() {
        val phones = memory.phones()
        Diag.log(TAG, "dewidebug forgetting everything: ${phones.size} paired phone(s), and what other apps may do")
        pairing.cancel()
        phones.forEach { forget(it.id) }
        session?.leave()
        others.forgetAll()
        lost = null
        draw()
    }

    public fun forget(phoneId: String) {
        val phone = memory.phones().firstOrNull { it.id == phoneId } ?: return
        Diag.log(TAG, "dewidebug ${phone.inLogs} is forgotten")
        memory.forget(phoneId)
        home.settle()
        session?.takeIf { it.phoneId == phoneId }?.leave()
        if (lost == phone.name) lost = null
        draw()
    }

    private fun endVisits() {
        lookedAtMs = clock()
        home.settle()
        val now = today()
        memory.phones().forEach { phone ->
            val before = phone.visit ?: return@forEach
            val inUse = session?.phoneId == phone.id || home.playsFor(phone.id)
            val visit = if (inUse) before.usedAt(now) else before
            when {
                visit.isOver(now) -> {
                    val began = (now - visit.beganMs) / MS_PER_MIN
                    val quiet = (now - visit.usedMs) / MS_PER_MIN
                    Diag.log(TAG, "dewidebug the visit of ${phone.inLogs} is over [min=$began, quiet=$quiet]")
                    forget(phone.id)
                }
                visit.usedMs - before.usedMs >= NOTES_USE_MS -> memory.renew(phone.id) { it.with(visit) }
            }
        }
    }

    public fun tick() {
        pairing.tick()
        others.tick()
        if (clock() - lookedAtMs >= LOOKS_MS) endVisits()
        if (session == null && others.isPlaying) draw()
    }

    public fun press(key: TvKey): Boolean {
        val current = inFront ?: return others.press(key)
        if (current.loaded == null) return false
        val player = current.player
        val playing = player.now().playing
        when (key) {
            TvKey.PLAY_PAUSE -> current.ask("playpause") { if (playing) player.pause() else player.play() }
            TvKey.PLAY -> if (!playing) current.ask("playpause") { player.play() }
            TvKey.PAUSE -> if (playing) current.ask("playpause") { player.pause() }
            TvKey.BACK -> current.ask("back") {}
            TvKey.FORWARD -> current.ask("forward") {}
            TvKey.PREVIOUS -> current.ask("previous") {}
            TvKey.NEXT -> current.ask("next") {}
        }
        return true
    }

    @Synchronized
    private fun invited(invitation: TvInvitation) {
        val before = session
        session = null
        before?.leave()
        others.aPhoneComes()
        if (!home.holds) player.stop()
        lost = null
        pairing.cancel()
        val next = TvSession(
            line = TvLine(PhoneWay(invitation), facts(), player::canPlay),
            player = floor.seat(isHome = false, onTakes = home::reportSoon),
            timings = timings,
            clock = clock,
            onChange = ::draw,
            onOver = ::over,
        )
        session = next
        next.start()
        draw()
    }

    @Synchronized
    private fun over(ended: TvSession, why: TvOver) {
        if (session !== ended) return
        session = null
        lost = ended.phone.takeIf { why == TvOver.LOST }
        ended.player.stop()
        draw()
    }

    @Synchronized
    private fun unlessSomebodyIsHere(work: () -> Unit): Boolean {
        val free = session == null && pairingShown == null && !home.isPlaying
        if (free) work()
        return free
    }

    private fun draw(): Unit = synchronized(drawing) { onFace(face()) }

    private fun face(): TvFace {
        val current = inFront
        val shown = pairingShown
        val loaded = current?.loaded
        return when {
            shown != null -> TvFace.Pairing(shown)
            current == null ->
                others.face ?: TvFace.Waiting(facts().name, memory.phones().map { it.known }, lost, home.standing)
            loaded == null -> TvFace.Ready(current.phone, current.coming)
            else -> playing(current, loaded)
        }
    }

    private fun playing(current: TvSession, loaded: TvLoad): TvFace {
        val said = current.phoneNow?.takeIf { it.here && it.title.isNotBlank() }
        val now = current.player.now()
        val shown = current.refused?.let { now.copy(playing = false, buffering = false, failure = it) } ?: now
        val from = if (current.homeKey == null) TvFrom.PHONE else TvFrom.HOME
        return TvFace.Playing(current.phone, said?.title ?: loaded.title, said?.by, shown, current.coming, from)
    }

    internal companion object {
        private const val TAG = "tv-receiver"
        private const val NANOS_PER_MS = 1_000_000L
        private const val MS_PER_MIN = 60_000L
        private const val NOTES_USE_MS = 10 * MS_PER_MIN
        const val LOOKS_MS = MS_PER_MIN
    }
}
