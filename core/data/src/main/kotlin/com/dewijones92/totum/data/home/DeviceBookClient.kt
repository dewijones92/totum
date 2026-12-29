package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.ask.AskJson
import kotlinx.serialization.KSerializer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

public interface DeviceBookApi {
    /** What is known about [signedIn], and the home server lets go of what it knows about anybody else. */
    public suspend fun about(signedIn: List<String>): HomeAnswer<List<KnownDevice>>

    public suspend fun tell(told: DeviceTold): HomeAnswer<Unit>

    public suspend fun forget(signIn: String): HomeAnswer<Unit>
}

/** The home server's book about the signed-in devices. No line it logs holds an address, a place or a name. */
public class DeviceBookClient(client: OkHttpClient, private val base: () -> String, token: () -> String) :
    DeviceBookApi {
    /** With misses of its own: a phone that is a release ahead of the Pi tells nothing for a while, and that is all. */
    private val pi = HomePiCall(client, token, "devices", PiRouteMisses(), quotesAnswers = false)
    private val json = "application/json".toMediaType()

    override suspend fun about(signedIn: List<String>): HomeAnswer<List<KnownDevice>> =
        pi.call(
            "what is known of ${signedIn.size} device(s)",
            asking(PATH, DevicesAsk(signedIn), DevicesAsk.serializer()),
        ) { AskJson.decodeFromString(DeviceBook.serializer(), it).devices }

    override suspend fun tell(told: DeviceTold): HomeAnswer<Unit> =
        pi.call("telling about this device", asking(TELL, told, DeviceTold.serializer())) { }

    override suspend fun forget(signIn: String): HomeAnswer<Unit> =
        pi.call("forgetting a device", asking(FORGET, DeviceGone(signIn), DeviceGone.serializer())) { }

    private fun <T> asking(path: String, body: T, serializer: KSerializer<T>): () -> Request.Builder = {
        Request.Builder().url("${base()}$path").post(AskJson.encodeToString(serializer, body).toRequestBody(json))
    }

    public companion object {
        public const val PATH: String = "/devices"
        public const val TELL: String = "/devices/tell"
        public const val FORGET: String = "/devices/forget"
    }
}
