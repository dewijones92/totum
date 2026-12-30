package com.dewijones92.totum.cli.serve.power

import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** A TV that finishes the TLS handshake at once and then never says a word. */
internal class SilentAfterTls : AutoCloseable {
    private val shaken = AtomicInteger()
    private val held = CopyOnWriteArrayList<SSLSocket>()
    private val server = serving.sslContext().serverSocketFactory.createServerSocket(0) as SSLServerSocket

    val url: String get() = "wss://127.0.0.1:${server.localPort}"

    val handshakes: Int get() = shaken.get()

    init {
        thread(isDaemon = true, name = "silent-after-tls") {
            while (!server.isClosed) {
                runCatching {
                    val socket = server.accept() as SSLSocket
                    held += socket
                    socket.startHandshake()
                    shaken.incrementAndGet()
                }
            }
        }
    }

    override fun close() {
        server.close()
        held.forEach { it.close() }
    }

    private companion object {
        val serving: HandshakeCertificates = HandshakeCertificates.Builder()
            .heldCertificate(HeldCertificate.Builder().build())
            .build()
    }
}
