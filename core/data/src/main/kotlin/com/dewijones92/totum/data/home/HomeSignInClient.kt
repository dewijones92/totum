package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.data.ask.AskJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

@Serializable
public data class HomeSignedIn(val token: String, val key: String = "") {
    override fun toString(): String = "HomeSignedIn(token=***, key=${if (key.isBlank()) "none" else "***"})"
}

/** Swaps the code of a finished sign-in for this phone's own token. */
public class HomeSignInClient(
    private val client: OkHttpClient,
    private val hostOf: (base: String) -> String = { "https://${HomeServerHosts.app(it)}" },
) {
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

    /** Ends the sign-in that [token] stands for, and no other: this device's old one, once it has a new one. */
    public suspend fun end(base: String, token: String): Unit = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("${hostOf(base)}/auth/signout")
            .header(HomeServerAuth.HEADER, token)
            .post(ByteArray(0).toRequestBody())
            .build()
        try {
            val code = client.newCall(request).execute().use { it.code }
            Diag.log("auth", "dewidebug ending this device's old sign-in: HTTP $code (401: the server had replaced it)")
        } catch (failure: IOException) {
            Diag.warn("auth", "ending this device's old sign-in failed; it is listed until it runs out", failure)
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
