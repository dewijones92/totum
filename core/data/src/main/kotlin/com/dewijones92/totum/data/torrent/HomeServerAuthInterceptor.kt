package com.dewijones92.totum.data.torrent

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

public class HomeServerAuthInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        request.tag(SignOutThere::class.java)?.let { return chain.proceed(it.onlyThere(request)) }
        val headers = HomeServerAuth.headersFor(request.url.host)
        if (headers.isEmpty()) {
            if (request.header(HomeServerAuth.HEADER) == null) return chain.proceed(request)
            Diag.log(TAG, "token taken off a request to ${request.url.host}: not the home server")
            return chain.proceed(request.newBuilder().removeHeader(HomeServerAuth.HEADER).build())
        }
        if (request.header(HomeServerAuth.HEADER) != null) return chain.proceed(request)
        return chain.proceed(request.newBuilder().apply { headers.forEach { (k, v) -> header(k, v) } }.build())
    }
}

/**
 * The server that gave [token], and the one place where that token may go. It hangs on the one request that signs out,
 * also after a redirect, and is no part of the settings: those can name another server by the time this is sent.
 */
private class SignOutThere(private val server: HttpUrl, private val token: String) {
    fun onlyThere(request: Request): Request {
        val url = request.url
        val bare = request.newBuilder().removeHeader(HomeServerAuth.HEADER)
        if (url.isHttps && url.host == server.host && url.port == server.port) {
            return bare.header(HomeServerAuth.HEADER, token).build()
        }
        Diag.log(TAG, "dewidebug a sign-out goes without its token: this is not the server that gave it, over https")
        return bare.build()
    }
}

/** Ends the sign-in that [token] stands for at [server], which gave it. No other request can take a token there. */
internal fun signOutRequest(server: String, token: String): Request {
    val url = "$server/auth/signout".toHttpUrl()
    return Request.Builder().url(url)
        .tag(SignOutThere::class.java, SignOutThere(url, token))
        .post(ByteArray(0).toRequestBody())
        .build()
}

private const val TAG = "auth"

public fun OkHttpClient.Builder.sendingTheHomeToken(): OkHttpClient.Builder =
    addNetworkInterceptor(HomeServerAuthInterceptor())
