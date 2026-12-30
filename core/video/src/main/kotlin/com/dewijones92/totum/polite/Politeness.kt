package com.dewijones92.totum.polite

import com.dewijones92.totum.common.BotBackOff
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.RequestMeter
import com.dewijones92.totum.ytdlp.YtDlpEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.merge
import okhttp3.OkHttpClient
import java.time.Instant

class Politeness(
    val gate: PoliteGate = PoliteGate(),
    val botBackOff: BotBackOff = BotBackOff(),
    val meter: RequestMeter = RequestMeter(),
    val now: () -> Long = System::currentTimeMillis,
) {
    val quiet: Boolean
        get() = (gate.slowDown.value?.untilMs ?: 0) > now()

    /** Whether YouTube told us to wait, in either way: too many requests, or a check for bots. */
    val asksToWait: Boolean
        get() = quiet || (botBackOff.until.value ?: 0) > now()

    /** The moment of the last refusal in either way, told at once, also when the wait ends before anybody looks. */
    val refusals: Flow<Long> = merge(gate.refusedAt, botBackOff.refusedAt).filterNotNull()

    fun gated(engine: YtDlpEngine): YtDlpEngine = PoliteYtDlpEngine(engine, gate, botBackOff)

    fun gated(client: OkHttpClient.Builder): OkHttpClient.Builder =
        client.addInterceptor(PoliteInterceptor(gate, meter))

    fun diagnostics(): Map<String, String> = buildMap {
        val slow = gate.slowDown.value
        put(
            "polite.slowDown",
            slow?.let {
                "until ${Instant.ofEpochMilli(it.untilMs)} since ${Instant.ofEpochMilli(it.sinceMs)} (${it.reason})"
            } ?: "none",
        )
        put("polite.botBackOff", botBackOff.until.value?.let { "until ${Instant.ofEpochMilli(it)}" } ?: "none")
        putAll(gate.diagnostics())
        meter.lastHour().forEach { (host, line) -> put("polite.lastHour.$host", line) }
    }
}
