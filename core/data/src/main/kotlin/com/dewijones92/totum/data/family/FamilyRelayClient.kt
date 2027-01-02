package com.dewijones92.totum.data.family

import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.home.PiRouteMisses
import com.dewijones92.totum.data.targets.TargetsJson
import kotlinx.serialization.KSerializer
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

public interface FamilyRelayApi {
    public suspend fun ask(ask: FamilyAsk): HomeAnswer<FamilyPassed>

    public suspend fun listen(listen: FamilyListen): HomeAnswer<FamilyHeard>

    public suspend fun answer(answer: FamilyAnswer): HomeAnswer<FamilyOk>

    public suspend fun tell(told: FamilyTold): HomeAnswer<FamilyOk>

    public suspend fun look(look: FamilyLook): HomeAnswer<FamilySights>
}

public class FamilyRelayClient(client: OkHttpClient, private val base: () -> String, token: () -> String) :
    FamilyRelayApi {
    private val patient = client.newBuilder().readTimeout(PATIENCE_MS, TimeUnit.MILLISECONDS).build()
    private val misses = PiRouteMisses()
    private val pi = HomePiCall(patient, token, TAG, misses, quotesAnswers = false)

    /** OkHttp runs five calls to one server at once. These wait for long, so they are counted apart. */
    private val questions = HomePiCall(
        patient.newBuilder().dispatcher(Dispatcher()).build(),
        token,
        TAG,
        misses,
        quotesAnswers = false,
        onlyAsks = true,
    )
    private val json = "application/json".toMediaType()

    override suspend fun ask(ask: FamilyAsk): HomeAnswer<FamilyPassed> =
        post(FamilyWire.ASK, ask, FamilyAsk.serializer(), FamilyPassed.serializer())

    /** Whoever is cancelled while it waits is free at once, and not when the server has answered. */
    override suspend fun listen(listen: FamilyListen): HomeAnswer<FamilyHeard> =
        post(FamilyWire.LISTEN, listen, FamilyListen.serializer(), FamilyHeard.serializer(), questions)

    override suspend fun answer(answer: FamilyAnswer): HomeAnswer<FamilyOk> =
        post(FamilyWire.ANSWER, answer, FamilyAnswer.serializer(), FamilyOk.serializer())

    override suspend fun tell(told: FamilyTold): HomeAnswer<FamilyOk> =
        post(FamilyWire.TELL, told, FamilyTold.serializer(), FamilyOk.serializer())

    override suspend fun look(look: FamilyLook): HomeAnswer<FamilySights> =
        post(FamilyWire.LOOK, look, FamilyLook.serializer(), FamilySights.serializer(), questions)

    private suspend fun <A, B> post(
        path: String,
        body: A,
        sends: KSerializer<A>,
        reads: KSerializer<B>,
        by: HomePiCall = pi,
    ): HomeAnswer<B> {
        val sent = TargetsJson.encodeToString(sends, body).toRequestBody(json)
        return by.call("POST $path", { Request.Builder().url("${base()}$path").post(sent) }) {
            TargetsJson.decodeFromString(reads, it)
        }
    }

    private companion object {
        const val TAG = "family"
        const val PATIENCE_MS = FamilyWire.IDLE_LISTEN_MS + 15_000
    }
}
