package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import com.dewijones92.totum.playback.cast.queryOf
import kotlinx.serialization.encodeToString

public class TvInvitation(public val phone: PairedPhone, public val base: String, public val key: String) {
    override fun toString(): String = "TvInvitation($phone, $base)"
}

public class TvPort(
    private val about: () -> TvAbout,
    private val pairing: TvPairing,
    private val memory: TvMemory,
    private val clock: () -> Long = System::currentTimeMillis,
    private val today: () -> Long = System::currentTimeMillis,
    private val onInvited: (TvInvitation) -> Unit,
) {
    private val given = LinkedHashMap<String, Long>()

    public fun reply(request: HttpRequest): HttpReply {
        val path = request.path.substringBefore('?')
        val query = runCatching { queryOf(request.path) }.getOrNull()
        return when {
            query == null || request.method != "GET" -> no(TvNo(TvRefusal.NOT_UNDERSTOOD.name))
            path == TvWire.ABOUT -> yes(TvWire.json.encodeToString(about()))
            path == TvWire.PAIR_START -> pairStart(query)
            path == TvWire.PAIR_FINISH -> pairFinish(query)
            path == TvWire.ONCE -> once(request, query)
            path == TvWire.COME -> come(request, query)
            else -> no(TvNo(TvRefusal.NOT_UNDERSTOOD.name))
        }
    }

    private fun pairStart(query: Map<String, String>): HttpReply {
        val phone = query["phone"]?.takeIf { it.isNotBlank() && it.length <= ID_CHARS }
        val name = query["name"].orEmpty().filterNot(Char::isISOControl).trim().take(NAME_CHARS)
        if (phone == null || name.isEmpty()) return no(TvNo(TvRefusal.NOT_UNDERSTOOD.name))
        return answer(pairing.start(phone, name))
    }

    private fun pairFinish(query: Map<String, String>): HttpReply {
        val key = TvWire.bytes(query["key"])
        val proof = TvWire.bytes(query["proof"])
        if (key == null || proof == null) return no(TvNo(TvRefusal.NOT_UNDERSTOOD.name))
        val visit = TvVisit(today()).takeIf { StayChoice.of(query[TvWire.STAY]) == StayChoice.VISIT }
        return answer(pairing.finish(query["attempt"].orEmpty(), key, proof, visit))
    }

    private fun answer(answer: TvPairingAnswer): HttpReply = when (answer) {
        is TvPairingAnswer.Offer -> yes(TvWire.json.encodeToString(answer.offer))
        is TvPairingAnswer.Paired -> yes(TvWire.json.encodeToString(answer.proof))
        is TvPairingAnswer.No -> no(answer.no)
    }

    private fun phoneOf(query: Map<String, String>): PairedPhone? =
        memory.phones().firstOrNull { it.id == query["phone"] && it.visit?.isOpen(today()) != false }

    private fun once(request: HttpRequest, query: Map<String, String>): HttpReply {
        val phone = phoneOf(query)
        if (phone != null) {
            val once = newOnce()
            val proof = TvKeys.prove(phone.secret, once, query["dare"].orEmpty())
            return yes(TvWire.json.encodeToString(TvOnce(once, proof)))
        }
        Diag.warn(TAG, "dewidebug ${request.from} asked for a one-use number, but is not a paired phone")
        return no(TvNo(TvRefusal.NOT_PAIRED.name))
    }

    private fun come(request: HttpRequest, query: Map<String, String>): HttpReply {
        val phone = phoneOf(query)
        val signed = request.path.substringBeforeLast(TvWire.SIGNATURE)
        val signature = request.path.substringAfterLast(TvWire.SIGNATURE, "")
        if (phone == null || !TvKeys.signed(phone.secret, "${request.method} $signed", signature)) {
            Diag.warn(TAG, "dewidebug ${request.from} asked this TV to come, but is not a phone it is paired with")
            return no(TvNo(TvRefusal.NOT_PAIRED.name))
        }
        val once = query["once"].orEmpty()
        val port = query["port"]?.toIntOrNull()?.takeIf { it in PORTS }
        val refusal = when {
            !use(once) -> TvRefusal.TOO_LATE
            port == null -> TvRefusal.NOT_UNDERSTOOD
            else -> null
        }
        if (refusal != null) {
            Diag.warn(TAG, "dewidebug \"${phone.name}\" asked this TV to come, but: $refusal")
            return no(TvNo(refusal.name))
        }
        val host = if (':' in request.from) "[${request.from}]" else request.from
        Diag.log(TAG, "dewidebug \"${phone.name}\" (${phone.inLogs}) asks this TV to come to $host:$port")
        val known = keepsWhatItSays(phone, query)
        onInvited(TvInvitation(known, "http://$host:$port", TvKeys.screenKey(phone.secret, once)))
        return yes("{}")
    }

    private fun keepsWhatItSays(phone: PairedPhone, query: Map<String, String>): PairedPhone {
        val now = phone.called(StayChoice.of(query[TvWire.STAY]), today())
        if (now.visit == phone.visit) return phone
        if ((now.visit == null) != (phone.visit == null)) {
            Diag.log(TAG, "dewidebug \"${phone.name}\" says whose TV this is [visit=${now.visit != null}]")
        }
        memory.renew(now)
        return now
    }

    @Synchronized
    private fun newOnce(): String {
        forgetOld()
        while (given.size >= MOST_GIVEN) given.remove(given.keys.first())
        return TvPairing.randomId().also { given[it] = clock() }
    }

    @Synchronized
    private fun use(once: String): Boolean {
        forgetOld()
        return given.remove(once) != null
    }

    private fun forgetOld() {
        val now = clock()
        given.entries.removeAll { now - it.value >= ONCE_LASTS_MS }
    }

    private fun yes(body: String) = HttpReply.Bytes(Http.OK, JSON, body.toByteArray())

    private fun no(why: TvNo) = HttpReply.Bytes(Http.FORBIDDEN, JSON, TvWire.json.encodeToString(why).toByteArray())

    internal companion object {
        private const val TAG = "tv-receiver"
        private const val JSON = "application/json"
        private const val ID_CHARS = 64
        private const val NAME_CHARS = 40
        private const val MOST_GIVEN = 32
        const val ONCE_LASTS_MS = 30_000L
        private val PORTS = 1_024..65_535
    }
}
