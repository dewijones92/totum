package com.dewijones92.totum.data.testing

import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.data.torrent.sendingTheHomeToken
import mockwebserver3.MockWebServer
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.net.InetAddress

/**
 * A home server over https under its real kind of name, and under those of its neighbours, so that a test can see which
 * of them was given a token. A request says in its `Host` header whom it was meant for.
 */
public class HomesOverTls : AutoCloseable {
    public val server: MockWebServer = MockWebServer()

    /** Runs before each address is looked up, which is before anything is sent. */
    public var lookingUp: (host: String) -> Unit = {}

    /** One name to a connection, as with servers that are not the same one. */
    public val client: OkHttpClient = OkHttpClient.Builder()
        .sslSocketFactory(trusting.sslSocketFactory(), trusting.trustManager)
        .protocols(listOf(Protocol.HTTP_1_1))
        .dns(
            object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    lookingUp(hostname)
                    return listOf(InetAddress.getByName("localhost"))
                }
            },
        )
        .sendingTheHomeToken()
        .build()

    public fun start() {
        server.useHttps(serving.sslSocketFactory())
        server.start()
    }

    /** Where the home server of [base] is, as [HomeServerHosts] has it. */
    public fun hostOf(base: String): String = "https://${nameOf(base)}"

    /** What the `Host` header says of a request to the home server of [base]. */
    public fun nameOf(base: String): String = "${HomeServerHosts.app(base)}:${server.port}"

    override fun close() {
        server.close()
    }

    public companion object {
        public const val HOME: String = "home.example"
        public const val OTHER: String = "other.example"

        /** The name of [HOME]'s server is the end of this one's. */
        public const val LONGER: String = "a.totum.home.example"

        private val certificate = HeldCertificate.Builder()
            .addSubjectAlternativeName(HomeServerHosts.app(HOME))
            .addSubjectAlternativeName(HomeServerHosts.app(OTHER))
            .addSubjectAlternativeName(LONGER)
            .build()
        private val serving = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        private val trusting = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    }
}
