package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.control.JdkUpnpHttp

public sealed interface TvFace {
    public data class Waiting(val name: String, val phones: Int, val lost: String? = null) : TvFace

    public data class Pairing(val shown: TvPairingShown) : TvFace

    public data class Ready(val phone: String, val coming: Boolean = false) : TvFace

    public data class Playing(
        val phone: String,
        val title: String,
        val by: String?,
        val now: TvPlayerNow,
        val coming: Boolean = false,
    ) : TvFace
}

public enum class TvKey { PLAY_PAUSE, PLAY, PAUSE, BACK, FORWARD, PREVIOUS, NEXT }

public class TvReceiver(
    private val memory: TvMemory,
    private val facts: () -> TvFacts,
    private val player: TvPlayer,
    private val timings: TvTimings = TvTimings(),
    private val clock: () -> Long = { System.nanoTime() / NANOS_PER_MS },
    newPin: () -> String = TvPairing::randomPin,
    private val onScreen: () -> Boolean = { true },
    private val onFace: (TvFace) -> Unit,
) {
    @Volatile private var session: TvSession? = null

    @Volatile private var pairingShown: TvPairingShown? = null

    @Volatile private var lost: String? = null

    private val drawing = Any()

    private val pairing = TvPairing(
        tvId = { facts().id },
        memory = memory,
        clock = clock,
        whyNotNow = {
            when {
                session?.loaded != null -> TvRefusal.BUSY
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
        onInvited = ::invited,
    )

    private val server = CastHttpServer(handle = port::reply, ownPageOnly = { true }, door = TvDoor(clock))

    public fun start(preferredPort: Int = TvWire.PORT): Int {
        player.onChange = {
            session?.reportSoon()
            draw()
        }
        val bound = server.start(preferredPort)
        Diag.log(TAG, "dewidebug this TV waits for a phone on port $bound [paired phones=${memory.phones().size}]")
        draw()
        return bound
    }

    public fun stop() {
        server.stop()
        pairing.cancel()
        session?.leave()
    }

    public fun leave(): Boolean {
        if (pairing.cancel()) return true
        val current = session ?: return false
        current.leave()
        return true
    }

    public fun forgetPhones() {
        Diag.log(TAG, "dewidebug forgetting ${memory.phones().size} paired phone(s)")
        memory.forgetAll()
        session?.leave()
        draw()
    }

    public fun tick(): Unit = pairing.tick()

    public fun press(key: TvKey): Boolean {
        val current = session?.takeIf { it.loaded != null } ?: return false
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
        player.stop()
        lost = null
        pairing.cancel()
        val next = TvSession(
            line = TvLine(
                invitation = invitation,
                facts = facts(),
                polls = JdkUpnpHttp(POLL_READ_MS, CONNECT_MS, followsRedirects = false),
                calls = JdkUpnpHttp(CALL_READ_MS, CONNECT_MS, followsRedirects = false),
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

    private fun draw(): Unit = synchronized(drawing) { onFace(face()) }

    private fun face(): TvFace {
        val current = session
        val shown = pairingShown
        val loaded = current?.loaded
        return when {
            shown != null -> TvFace.Pairing(shown)
            current == null -> TvFace.Waiting(facts().name, memory.phones().size, lost)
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

    private companion object {
        const val TAG = "tv-receiver"
        const val NANOS_PER_MS = 1_000_000L
        const val CONNECT_MS = 5_000
        const val CALL_READ_MS = 5_000
        const val POLL_READ_MS = 30_000
    }
}
