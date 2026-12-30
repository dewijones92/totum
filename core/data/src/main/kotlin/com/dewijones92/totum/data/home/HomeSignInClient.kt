package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.torrent.signOutRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

@Serializable
public data class HomeSignedIn(val token: String, val key: String = "") {
    override fun toString(): String = "HomeSignedIn(token=***, key=${if (key.isBlank()) "none" else "***"})"
}

/** Swaps the code of a finished sign-in for this phone's own token. */
public class HomeSignInClient(
    private val client: OkHttpClient,
    endsWithin: Duration = 30.seconds,
    private val hostOf: (base: String) -> String = { "https://${HomeServerHosts.app(it)}" },
) {
    /** With an end to the whole of it, so that a server that is gone for good does not keep an old token in memory. */
    private val ending = client.newBuilder().callTimeout(endsWithin.toJavaDuration()).build()

    public suspend fun swap(link: SignInLink.Swap): HomeAnswer<HomeSignedIn> = withContext(Dispatchers.IO) {
        val body = FormBody.Builder().add("code", link.code).add("code_verifier", link.verifier).build()
        val request = Request.Builder().url("${hostOf(link.base)}/auth/exchange").post(body).build()
        try {
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                Diag.log("auth", "dewidebug swapping the sign-in code: HTTP ${response.code}")
                if (response.isSuccessful) signedIn(text) else HomeAnswer.No(refusal(response.code), response.code)
            }
        } catch (failure: IOException) {
            Diag.warn("auth", "swapping the sign-in code failed", failure)
            HomeAnswer.No(HomePiCall.DID_NOT_ANSWER, unreachable = true)
        }
    }

    /** Ends the sign-in that [token] stands for, and no other. [base] is the server that gave it. */
    public suspend fun end(base: String, token: String): Unit = withContext(Dispatchers.IO) {
        val request = signOutRequest(hostOf(base), token)
        try {
            val code = ending.newCall(request).execute().use { it.code }
            Diag.log("auth", "dewidebug ending a sign-in of this device: HTTP $code (401: it had ended already)")
        } catch (failure: IOException) {
            // Its message can hold the address of a server that somebody has left.
            val how = failure.javaClass.simpleName
            Diag.warn("auth", "ending a sign-in of this device: not reached ($how); it is listed until it runs out")
        }
    }

    private fun signedIn(text: String): HomeAnswer<HomeSignedIn> =
        runCatching { AskJson.decodeFromString(HomeSignedIn.serializer(), text) }.getOrNull()
            ?.takeIf { it.token.isNotBlank() }
            ?.let { HomeAnswer.Ok(it) }
            ?: HomeAnswer.No(HomePiCall.MADE_NO_SENSE)

    private fun refusal(code: Int): String =
        if (code == HTTP_BAD_REQUEST) RAN_OUT else HomePiCall.reasonFor(code, null)

    public companion object {
        public const val RAN_OUT: String = "⌛ That sign-in has run out. Start it again."
        private const val HTTP_BAD_REQUEST = 400
    }
}
