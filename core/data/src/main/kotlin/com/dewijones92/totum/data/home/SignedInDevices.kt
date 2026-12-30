package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.data.ask.AskJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** One device that is signed in to the home server. A time the server did not say is null. */
public data class SignedInDevice(
    val id: String,
    val name: String,
    val signedInAtMs: Long? = null,
    val lastUsedMs: Long? = null,
    val isThisOne: Boolean = false,
    val isTv: Boolean = false,
) {
    /** Without the name: people name a device after themselves, and a log can leave the phone. */
    override fun toString(): String = "SignedInDevice($id, isThisOne=$isThisOne, isTv=$isTv)"
}

/** What a TV shows the home server for as long as it is let in. Never logged. */
public class TvToken(public val token: String) {
    override fun toString(): String = "TvToken"
}

public interface SignedInDevicesApi {
    public suspend fun list(): HomeAnswer<List<SignedInDevice>>

    /** Ok once the server no longer knows [id], also when it had forgotten it already. */
    public suspend fun signOut(id: String): HomeAnswer<Unit>

    /** Lets a Totum TV in, to play its own queue and nothing else (ADR 332). A token it had before is over. */
    public suspend fun letATvIn(id: String, name: String, visit: Boolean): HomeAnswer<TvToken>
}

/** Who is signed in to the home server, and the way to end one of those sign-ins (ADR 341). */
public class SignedInDevicesClient(
    client: OkHttpClient,
    private val base: () -> String,
    token: () -> String,
    private val hostOf: (base: String) -> String = { "https://${HomeServerHosts.app(it)}" },
) : SignedInDevicesApi {
    private val pi = HomePiCall(client, token, TAG, quotesAnswers = false)

    override suspend fun list(): HomeAnswer<List<SignedInDevice>> =
        pi.call("the devices signed in", { Request.Builder().url("${hostOf(base())}/auth/devices") }) { devicesIn(it) }

    override suspend fun signOut(id: String): HomeAnswer<Unit> {
        val address = "${hostOf(base())}/auth/revoke".toHttpUrl().newBuilder().addQueryParameter("id", id).build()
        val answer = pi.call("ending the sign-in $id", { Request.Builder().url(address).post(NOTHING) }) { }
        val forgottenAlready = answer is HomeAnswer.No && answer.httpCode == HTTP_NOT_FOUND
        Diag.log(TAG, "dewidebug ending the sign-in $id -> $answer [gone already=$forgottenAlready]")
        return if (forgottenAlready) HomeAnswer.Ok(Unit) else answer
    }

    override suspend fun letATvIn(id: String, name: String, visit: Boolean): HomeAnswer<TvToken> {
        val form = FormBody.Builder().add("id", id).add("name", name).add("stay", if (visit) "visit" else "mine")
        val request = { Request.Builder().url("${hostOf(base())}/auth/tv").post(form.build()) }
        val answer = pi.call("letting the TV $id in", request) { tokenIn(it) }
        Diag.log(TAG, "dewidebug letting the TV $id in [visit=$visit] -> $answer")
        val isTooOld = answer is HomeAnswer.No && answer.httpCode == HTTP_NOT_FOUND
        return if (isTooOld) HomeAnswer.No(HomePiCall.NEEDS_UPDATING, HTTP_NOT_FOUND, piTooOld = true) else answer
    }

    private fun tokenIn(text: String): TvToken =
        TvToken(AskJson.parseToJsonElement(text).jsonObject.getValue("token").jsonPrimitive.content)

    /**
     * Reads what it knows of each entry and passes over the rest, so that a kind of device this app has never heard of
     * is still on the list: a sign-in that is not shown cannot be ended.
     */
    private fun devicesIn(text: String): List<SignedInDevice> {
        val entries = AskJson.parseToJsonElement(text).jsonArray
        val devices = entries.mapNotNull { entry -> (entry as? JsonObject)?.let(::deviceIn) }
        Diag.log(
            TAG,
            "dewidebug ${devices.size} device(s) signed in, ${devices.count { it.isTv }} of them TVs, this one " +
                "listed=${devices.any { it.isThisOne }}, ${entries.size - devices.size} entry(ies) without an id",
        )
        return devices
    }

    private fun deviceIn(entry: JsonObject): SignedInDevice? {
        fun text(key: String): String? = (entry[key] as? JsonPrimitive)?.contentOrNull
        fun time(key: String): Long? = text(key)?.toDoubleOrNull()?.takeIf { it > 0 }?.let { (it * MS_PER_S).toLong() }
        val id = text("id")?.takeIf { it.isNotBlank() } ?: return null
        return SignedInDevice(
            id = id,
            name = text("name").orEmpty().trim(),
            signedInAtMs = time("created"),
            lastUsedMs = time("lastUsed"),
            isThisOne = text("current") == "true",
            isTv = text("tv") == "true",
        )
    }

    private companion object {
        const val TAG = "devices"
        const val HTTP_NOT_FOUND = 404
        const val MS_PER_S = 1_000.0
        val NOTHING = ByteArray(0).toRequestBody()
    }
}
