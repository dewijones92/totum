package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.HttpDoor
import com.dewijones92.totum.playback.cast.discovery.SsdpDiscovery
import com.dewijones92.totum.playback.cast.tv.TvDoor
import com.dewijones92.totum.playback.cast.tv.TvWire
import java.util.UUID

public fun rendererIdOf(tvId: String): String =
    UUID.nameUUIDFromBytes("totum-tv-dlna:$tvId".toByteArray()).toString()

public class TvRenderer(
    private val apps: OtherApps,
    private val tvId: String,
    private val name: () -> String,
    private val clock: () -> Long = { System.nanoTime() / NANOS_PER_MS },
    private val door: () -> HttpDoor = { TvDoor(AT_ONCE, PER_SECOND) },
    private val searchPort: Int = SsdpDiscovery.MULTICAST_PORT,
    decoders: () -> Set<String>,
) {
    private class Running(val server: CastHttpServer, val events: RendererEvents, val presence: SsdpPresence)

    private val sink by lazy { WhatItPlays.sink(decoders()) }

    @Volatile private var running: Running? = null

    public val port: Int get() = running?.server?.port ?: -1

    internal val foundAt: Int get() = running?.presence?.port ?: -1

    @Synchronized
    public fun start(preferredPort: Int = TvWire.RENDERER_PORT): Int {
        running?.let { return it.server.port }
        val services = RendererServices(apps) { sink }.all
        val events = RendererEvents(clock)
        val answers = RendererPort(rendererIdOf(tvId), name, services, events)
        val server = CastHttpServer(
            handle = answers::reply,
            ownPageOnly = { true },
            door = door(),
            mostBody = RendererPort.MOST_BODY,
        )
        val presence = SsdpPresence(SsdpWords(rendererIdOf(tvId), services.map { it.type }), searchPort)
        apps.onHeard = events::somethingChanged
        val port = server.start(preferredPort)
        running = Running(server, events, presence)
        presence.start(port)
        Diag.log(TAG, "dewidebug other apps may send to this TV on port $port [it lists $sink]")
        return port
    }

    @Synchronized
    public fun stop() {
        val was = running ?: return
        running = null
        apps.onHeard = {}
        was.presence.stop()
        was.server.stop()
        was.events.stop()
        apps.letGo()
        Diag.log(TAG, "dewidebug other apps can no longer send to this TV")
    }

    public fun networkIsBack() {
        running?.presence?.again()
    }

    private companion object {
        const val TAG = "tv-dlna"
        const val AT_ONCE = 60.0
        const val PER_SECOND = 20.0
        const val NANOS_PER_MS = 1_000_000L
    }
}
