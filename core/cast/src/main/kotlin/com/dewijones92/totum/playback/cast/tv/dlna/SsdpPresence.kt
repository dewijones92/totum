package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.discovery.SsdpDiscovery
import com.dewijones92.totum.playback.cast.tv.TvDoor
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.SocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

internal class SsdpPresence(
    private val words: SsdpWords,
    private val listenAt: Int = SsdpDiscovery.MULTICAST_PORT,
    private val waitMs: (Long) -> Long = { most -> Random.nextLong(most + 1) },
) {
    private class Open(val socket: MulticastSocket, val nets: List<HomeNet>)

    private val group = InetAddress.getByName(SsdpDiscovery.MULTICAST_HOST)
    private val waiting = AtomicInteger()

    @Volatile private var open: Open? = null

    @Volatile private var servedAt = 0

    @Volatile private var timer: ScheduledExecutorService? = null

    val port: Int get() = open?.socket?.localPort ?: -1

    @Synchronized
    fun start(servedAt: Int) {
        if (timer != null) return
        this.servedAt = servedAt
        timer = Executors.newSingleThreadScheduledExecutor { work ->
            Thread(work, "tv-dlna-ssdp").apply { isDaemon = true }
        }.also { it.scheduleWithFixedDelay({ sayAgain() }, EVERY_MS, EVERY_MS, TimeUnit.MILLISECONDS) }
        reopen()
    }

    fun again() {
        later(0) { reopen() }
    }

    @Synchronized
    fun stop() {
        timer?.shutdownNow()
        timer = null
        open?.let { now -> tellEverybody(now) { name, _ -> words.gone(name) } }
        close()
    }

    private fun sayAgain() {
        val now = open
        val isSame = now != null && now.nets.map { it.address }.toSet() == HomeNet.all().map { it.address }.toSet()
        if (now != null && isSame) sayHere(now) else reopen()
    }

    @Synchronized
    private fun reopen() {
        if (timer == null) return
        close()
        val notYet: SocketAddress? = null
        val socket = try {
            MulticastSocket(notYet).apply {
                reuseAddress = true
                bind(InetSocketAddress(listenAt))
                timeToLive = HOPS
            }
        } catch (e: IOException) {
            Diag.warn(TAG, "dewidebug port $listenAt is not free for being found; it tries again", e)
            later(RETRY_MS) { reopen() }
            return
        }
        val now = Open(socket, HomeNet.all().filter { joins(socket, it) })
        open = now
        Thread({ hear(now) }, "tv-dlna-heard").apply { isDaemon = true }.start()
        val where = now.nets.joinToString { it.card.name }.ifEmpty { "no network" }
        Diag.log(
            TAG,
            "dewidebug this TV can be found by other apps on $where " +
                "[port ${socket.localPort}, described at port $servedAt]",
        )
        sayHere(now)
        later(SECOND_TIME_MS) { if (open === now) sayHere(now) }
    }

    private fun close() {
        open?.socket?.close()
        open = null
    }

    private fun joins(socket: MulticastSocket, net: HomeNet): Boolean = try {
        socket.joinGroup(InetSocketAddress(group, SsdpDiscovery.MULTICAST_PORT), net.card)
        true
    } catch (e: IOException) {
        Diag.warn(TAG, "dewidebug ${net.card.name} does not take part in being found", e)
        false
    }

    @Suppress("TooGenericExceptionCaught")
    private fun hear(on: Open) {
        val buffer = ByteArray(MOST_HEARD)
        while (!on.socket.isClosed) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                on.socket.receive(packet)
                heard(on, String(packet.data, packet.offset, packet.length, Charsets.ISO_8859_1), packet.socketAddress)
            } catch (e: IOException) {
                if (!on.socket.isClosed) {
                    Diag.warn(TAG, "dewidebug it no longer hears who is looking; it starts again", e)
                    later(RETRY_MS) { if (open === on) reopen() }
                }
                return
            } catch (e: RuntimeException) {
                Diag.warn(TAG, "dewidebug a search could not be read", e)
            }
        }
    }

    private fun heard(on: Open, text: String, from: SocketAddress) {
        val asker = (from as? InetSocketAddress)?.takeIf { TvDoor.isLocal(it.address) } ?: return
        val search = words.wantedBy(text) ?: return
        val isTaken = waiting.incrementAndGet() <= MOST_WAITING &&
            later(waitMs(search.longestMs)) { answer(on, search.matching, asker) }
        if (!isTaken) waiting.decrementAndGet()
    }

    private fun answer(on: Open, matching: List<String>, asker: InetSocketAddress) {
        waiting.decrementAndGet()
        try {
            val here = facing(asker)
            matching.forEach { name ->
                val said = words.answer(name, here, servedAt)
                on.socket.send(DatagramPacket(said, said.size, asker))
            }
        } catch (e: IOException) {
            Diag.log(TAG, "dewidebug ${asker.address.hostAddress} got no answer to its search: ${e.message}")
        }
    }

    private fun facing(asker: InetSocketAddress): InetAddress = DatagramSocket().use {
        it.connect(asker)
        it.localAddress
    }

    private fun sayHere(on: Open) = tellEverybody(on) { name, address -> words.here(name, address, servedAt) }

    @Synchronized
    private fun tellEverybody(on: Open, what: (String, InetAddress) -> ByteArray) {
        on.nets.forEach { net ->
            try {
                on.socket.networkInterface = net.card
                words.names.forEach { name ->
                    val said = what(name, net.address)
                    on.socket.send(DatagramPacket(said, said.size, group, SsdpDiscovery.MULTICAST_PORT))
                }
            } catch (e: IOException) {
                Diag.log(TAG, "dewidebug nothing could be said on ${net.card.name}: ${e.message}")
            }
        }
    }

    private fun later(afterMs: Long, work: () -> Unit): Boolean = try {
        timer?.schedule(Runnable { work() }, afterMs, TimeUnit.MILLISECONDS) != null
    } catch (e: RejectedExecutionException) {
        Diag.log(TAG, "dewidebug it has stopped being found, so this is not done: ${e.message}")
        false
    }

    private companion object {
        const val TAG = "tv-dlna"
        const val EVERY_MS = 300_000L
        const val SECOND_TIME_MS = 1_000L
        const val RETRY_MS = 30_000L
        const val HOPS = 2
        const val MOST_WAITING = 32
        const val MOST_HEARD = 4_096
    }
}
