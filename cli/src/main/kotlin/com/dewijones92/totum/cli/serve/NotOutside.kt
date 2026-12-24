package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

internal class NotOutside(val host: String) :
    IOException("🏠 $host is on the home network, so it is not fetched for a feed")

/**
 * Lets a request through only when the machine it reached is outside the home network. As a network interceptor it runs
 * after the name was looked up and again for each redirect, and before the request is sent.
 */
private class OutsideOnly(private val mayReach: (InetAddress) -> Boolean) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val reached = chain.connection()?.route()?.socketAddress?.address
        if (reached != null && mayReach(reached)) return chain.proceed(chain.request())
        val host = chain.request().url.host
        Diag.warn("home", "dewidebug $host led to $reached, which is not outside; the request was not sent")
        throw NotOutside(host)
    }
}

/**
 * Remembers a machine that is not outside from the moment it is called on, so also when it does not answer or when no
 * secure connection to it can be made. [OutsideOnly] looks only once there is a connection.
 */
private class HomeCalledOn(private val mayReach: (InetAddress) -> Boolean) : EventListener() {
    @Volatile var host: String? = null
        private set

    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
        val machine = inetSocketAddress.address
        if (machine == null || !mayReach(machine)) host = inetSocketAddress.hostString
    }
}

internal fun OkHttpClient.outsideOnly(mayReach: (InetAddress) -> Boolean): OkHttpClient =
    newBuilder().addNetworkInterceptor(OutsideOnly(mayReach)).build()

/**
 * Whether [url] and every redirect from it stay outside. For an address a player is handed and asks for itself: this
 * asks first, so it cannot answer for a server that says something else the second time. A server outside that does not
 * answer is left for the player to report.
 */
internal suspend fun OkHttpClient.staysOutside(url: String, mayReach: (InetAddress) -> Boolean): Boolean {
    val address = url.toHttpUrlOrNull() ?: return false
    // No second try at the host's other addresses: one that is not outside is answer enough.
    val home = HomeCalledOn(mayReach)
    val asking = outsideOnly(mayReach).newBuilder().retryOnConnectionFailure(false).eventListener(home)
        .callTimeout(ASK_TIMEOUT_S, TimeUnit.SECONDS).build()
    return withContext(Dispatchers.IO) {
        val inside = try {
            asking.newCall(Request.Builder().url(address).header("Range", "bytes=0-0").build()).execute().close()
            home.host
        } catch (e: NotOutside) {
            e.host
        } catch (e: IOException) {
            Diag.log("targets", "dewidebug ${address.host} did not answer before playing: ${e.message}")
            home.host
        }
        if (inside != null) {
            Diag.log("targets", "dewidebug ${address.host}: not handed to a player ($inside is not outside)")
        }
        inside == null
    }
}

/** An address on the public internet, and none that is private, this machine's own, or set aside. */
internal fun isOutside(address: InetAddress): Boolean = NOT_OUTSIDE.none { address in it }

private class Block(text: String) {
    private val base = InetAddress.getByName(text.substringBefore('/')).address
    private val bits = text.substringAfter('/').toInt()

    operator fun contains(address: InetAddress): Boolean {
        val bytes = address.address
        return bytes.size == base.size && (0 until bits).all { bitOf(bytes, it) == bitOf(base, it) }
    }

    private fun bitOf(bytes: ByteArray, at: Int): Int =
        (bytes[at / Byte.SIZE_BITS].toInt() shr (Byte.SIZE_BITS - 1 - at % Byte.SIZE_BITS)) and 1
}

private const val ASK_TIMEOUT_S = 10L

private val NOT_OUTSIDE = listOf(
    "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12", "192.0.0.0/24",
    "192.168.0.0/16", "198.18.0.0/15", "224.0.0.0/4", "240.0.0.0/4",
    "::/96", "64:ff9b::/96", "64:ff9b:1::/48", "2002::/16", "fc00::/7", "fe80::/10", "fec0::/10", "ff00::/8",
).map(::Block)
