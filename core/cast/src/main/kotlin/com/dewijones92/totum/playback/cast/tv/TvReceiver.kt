package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.control.JdkUpnpHttp
import com.dewijones92.totum.playback.cast.tv.dlna.NobodyElse
import com.dewijones92.totum.playback.cast.tv.dlna.OtherApps
import com.dewijones92.totum.playback.cast.tv.dlna.Sender
import com.dewijones92.totum.playback.cast.tv.dlna.SenderMemory

public sealed interface TvFace {
    public data class Waiting(
        val name: String,
        val phones: List<KnownPhone> = emptyList(),
        val lost: String? = null,
    ) : TvFace

    public data class Pairing(val shown: TvPairingShown) : TvFace

    public data class Asking(val sender: Sender) : TvFace

    public data class Ready(
        val phone: String,
        val coming: Boolean = false,
        val fromAnotherApp: Boolean = false,
    ) : TvFace

    public data class Playing(
        val phone: String,
        val title: String,
        val by: String?,
        val now: TvPlayerNow,
        val coming: Boolean = false,
        val fromAnotherApp: Boolean = false,
    ) : TvFace
}

public enum class TvKey { PLAY_PAUSE, PLAY, PAUSE, BACK, FORWARD, PREVIOUS, NEXT }

public class TvReceiver(
    private val memory: TvMemory,
    private val facts: () -> TvFacts,
    private val player: TvPlayer,
    private val timings: TvTimings = TvTimings(),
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

    public val others: OtherApps = OtherApps(senders, player, clock, ::unlessAPhoneIsHere, ::draw)

    private val pairing = TvPairing(
        tvId = { facts().id },
        memory = memory,
        clock = clock,
        whyNotNow = {
            when {
                session?.loaded != null || others.isPlaying -> TvRefusal.BUSY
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
        about = { facts().let { TvAbout(it.id, it.name, TvWire.VERSION, TvWire.OLDEST_UNDERSTOOD) } },
        pairing = pairing,
        memory = memory,
        clock = clock,
        today = today,
        onInvited = ::invited,
    )

    private val server = CastHttpServer(handle = port::reply, ownPageOnly = { true }, door = TvDoor(clock = clock))

    public fun start(preferredPort: Int = TvWire.PORT): Int {
        player.onChange = {
            session?.reportSoon()
            others.onHeard()
            draw()
        }
        endVisits()
        val bound = server.start(preferredPort)
        Diag.log(TAG, "dewidebug this TV waits for a phone on port $bound [paired phones=${memory.phones().size}]")
        draw()
        return bound
    }

    public fun stop() {
        server.stop()
        pairing.cancel()
        session?.leave()
        others.letGo()
    }

    public fun leave(): Boolean {
        if (pairing.cancel()) return true
        val current = session ?: return others.leave()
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
        Diag.log(TAG, "dewidebug \"${phone.name}\" is forgotten")
        memory.forget(phoneId)
        session?.takeIf { it.phoneId == phoneId }?.leave()
        if (lost == phone.name) lost = null
        draw()
    }

    private fun endVisits() {
        lookedAtMs = clock()
        val now = today()
        memory.phones().forEach { phone ->
            val before = phone.visit ?: return@forEach
            val visit = if (session?.phoneId == phone.id) before.usedAt(now) else before
            when {
                visit.isOver(now) -> {
                    val began = (now - visit.beganMs) / MS_PER_MIN
                    val quiet = (now - visit.usedMs) / MS_PER_MIN
                    Diag.log(TAG, "dewidebug the visit of \"${phone.name}\" is over [min=$began, quiet=$quiet]")
                    forget(phone.id)
                }
                visit.usedMs - before.usedMs >= NOTES_USE_MS -> memory.renew(phone.with(visit))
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
        val current = session ?: return others.press(key)
        if (current.loaded == null) return false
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
        player.stop()
        lost = null
        pairing.cancel()
        val next = TvSession(
            line = TvLine(
                invitation = invitation,
                facts = facts(),
                polls = JdkUpnpHttp(POLL_READ_MS, CONNECT_MS, followsRedirects = false),
                calls = JdkUpnpHttp(CALL_READ_MS, CONNECT_MS, followsRedirects = false),
                canPlay = player::canPlay,
            ),
            player = player,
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
        player.stop()
        draw()
    }

    @Synchronized
    private fun unlessAPhoneIsHere(work: () -> Unit): Boolean {
        val free = session == null && pairingShown == null
        if (free) work()
        return free
    }

    private fun draw(): Unit = synchronized(drawing) { onFace(face()) }

    private fun face(): TvFace {
        val current = session
        val shown = pairingShown
        val loaded = current?.loaded
        return when {
            shown != null -> TvFace.Pairing(shown)
            current == null -> others.face ?: TvFace.Waiting(facts().name, memory.phones().map { it.known }, lost)
            loaded == null -> TvFace.Ready(current.phone, current.coming)
            else -> playing(current, loaded)
        }
    }

    private fun playing(current: TvSession, loaded: TvLoad): TvFace {
        val said = current.phoneNow?.takeIf { it.here && it.title.isNotBlank() }
        val now = player.now()
        val shown = current.refused?.let { now.copy(playing = false, buffering = false, failure = it) } ?: now
        return TvFace.Playing(current.phone, said?.title ?: loaded.title, said?.by, shown, current.coming)
    }

    internal companion object {
        private const val TAG = "tv-receiver"
        private const val NANOS_PER_MS = 1_000_000L
        private const val MS_PER_MIN = 60_000L
        private const val NOTES_USE_MS = 10 * MS_PER_MIN
        const val LOOKS_MS = MS_PER_MIN
        private const val CONNECT_MS = 5_000
        private const val CALL_READ_MS = 5_000
        private const val POLL_READ_MS = 30_000
    }
}
