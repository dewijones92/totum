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
    clock: () -> Long = System::currentTimeMillis,
    private val today: () -> Long = System::currentTimeMillis,
    private val onLetIn: (PairedPhone, HomeKey) -> Unit = { _, _ -> },
    private val onInvited: (TvInvitation) -> Unit,
) {
    private val numbers = OneUseNumbers(clock)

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
            path == TvWire.HOME -> home(request, query)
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
        memory.phones().firstOrNull { it.id == query["phone"] && it.visit?.isOver(today()) != true }

    /** Its visit opens nothing yet, and the phone is not to take it for one that is over. */
    private val PairedPhone.isTooEarly get() = visit?.isTooEarly(today()) == true

    private fun once(request: HttpRequest, query: Map<String, String>): HttpReply {
        val phone = phoneOf(query)
        if (phone == null || phone.isTooEarly) {
            val why = if (phone == null) TvRefusal.NOT_PAIRED else TvRefusal.CLOCK_BEHIND
            Diag.warn(TAG, "dewidebug ${request.from} asked for a one-use number, but: $why [clock=${today()}]")
            return no(TvNo(why.name))
        }
        val once = numbers.give()
        val proof = TvKeys.prove(phone.secret, once, query["dare"].orEmpty())
        return yes(TvWire.json.encodeToString(TvOnce(once, proof)))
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
            !numbers.use(once) -> TvRefusal.TOO_LATE
            phone.isTooEarly -> TvRefusal.CLOCK_BEHIND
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

    private fun home(request: HttpRequest, query: Map<String, String>): HttpReply {
        val phone = phoneOf(query) ?: return no(TvNo(TvRefusal.NOT_PAIRED.name))
        val sealed = TvSeal(phone.secret, SealedTo.THE_TV, SealedFor.HOME_KEY)
        val opened = sealed.open(query["once"].orEmpty(), query["sealed"].orEmpty(), numbers)
        val key = (opened as? Unsealed.Yes)?.let { HomeKey.read(it.text) }
        val refusal = when {
            opened == Unsealed.No.NOT_FROM_THE_PAIRED_ONE -> TvRefusal.NOT_PAIRED
            opened == Unsealed.No.USED_OR_TOO_OLD -> TvRefusal.TOO_LATE
            phone.isTooEarly -> TvRefusal.CLOCK_BEHIND
            key == null -> TvRefusal.NOT_UNDERSTOOD
            else -> null
        }
        if (key == null || refusal != null) {
            Diag.warn(TAG, "dewidebug ${request.from} would let this TV play from home, but: $refusal")
            return no(TvNo((refusal ?: TvRefusal.NOT_UNDERSTOOD).name))
        }
        Diag.log(TAG, "dewidebug ${phone.inLogs} lets this TV play from home, with no phone there")
        onLetIn(phone, key)
        return yes("{}")
    }

    private fun keepsWhatItSays(phone: PairedPhone, query: Map<String, String>): PairedPhone {
        val now = phone.called(StayChoice.of(query[TvWire.STAY]), today())
        if (now.visit == phone.visit) return phone
        if ((now.visit == null) != (phone.visit == null)) {
            Diag.log(TAG, "dewidebug \"${phone.name}\" says whose TV this is [visit=${now.visit != null}]")
        }
        memory.renew(phone.id) { it.with(now.visit) }
        return now
    }

    private fun yes(body: String) = HttpReply.Bytes(Http.OK, JSON, body.toByteArray())

    private fun no(why: TvNo) = HttpReply.Bytes(Http.FORBIDDEN, JSON, TvWire.json.encodeToString(why).toByteArray())

    private companion object {
        const val TAG = "tv-receiver"
        const val JSON = "application/json"
        const val ID_CHARS = 64
        const val NAME_CHARS = 40
        val PORTS = 1_024..65_535
    }
}
