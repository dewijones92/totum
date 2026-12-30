package com.dewijones92.totum.data.family

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.playback.cast.family.FamilyNumbers
import com.dewijones92.totum.playback.cast.family.FamilySeal
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException

internal sealed interface Said {
    class Done(val done: FamilyDone) : Said

    class No(val no: HomeAnswer.No) : Said

    data object TooLate : Said
}

/** The reasons that an order was not carried out, for a person to read. */
internal object FamilyNos {
    private const val HTTP_FORBIDDEN = 403
    private const val HTTP_CONFLICT = 409
    private const val HTTP_GONE = 410
    const val HTTP_TOO_LARGE = 413
    private const val HTTP_UNPLAYABLE = 422
    private const val HTTP_BUSY = 429
    private const val HTTP_NO_ANSWER = 504

    val ASLEEP = HomeAnswer.No("😴 It is asleep or has no internet, so it was not delivered", HTTP_GONE)
    val NO_ANSWER = HomeAnswer.No("🤷 No answer came, so it is not known whether it was done", HTTP_NO_ANSWER)
    val BUSY = HomeAnswer.No("⏳ It is busy with what you asked before", HTTP_BUSY)
    val GAME_OPEN = HomeAnswer.No("🎮 A game is open there, so this was not done", HTTP_CONFLICT)
    val CHANGED = HomeAnswer.No("⚠️ The queue changed since you looked", HTTP_CONFLICT)
    val NOTHING_PLAYABLE = HomeAnswer.No("🚫 Nothing of this can play there", HTTP_UNPLAYABLE)
    val NOT_FROM_AFAR = HomeAnswer.No("🚧 That cannot be done from here yet", HTTP_UNPLAYABLE)
    val DOES_NOT_KNOW_US = HomeAnswer.No("🔒 It does not take orders from this phone any more", HTTP_FORBIDDEN)
    val TOO_OLD_THERE = HomeAnswer.No("⬆️ Totum needs an update there before it can do this", HTTP_UNPLAYABLE)
    val NOT_OURS = HomeAnswer.No("🔒 This phone does not control that device", HTTP_GONE)
    val TOO_LATE = HomeAnswer.No("⌛ It was too late when it got there, so it was not done", HTTP_GONE)
    val TOO_MUCH = HomeAnswer.No("📦 That is too much to send at once", HTTP_TOO_LARGE)
}

/** Seals an order, brings it to the home server in as many requests as it needs, and opens the answer. */
internal class FamilyPost(
    private val me: () -> FamilyId,
    private val relay: FamilyRelayApi,
    private val elapsed: () -> Long,
    private val working: CoroutineDispatcher,
) {
    suspend fun send(device: Adopted, view: FamilySeen, order: FamilyOrder): Said {
        val once = view.once.ifEmpty { NO_NUMBER_YET }
        val back = FamilyNumbers.unasked()
        val seal = FamilySeal(device.secret)
        val parts = withContext(working) {
            seal.seal(FamilySeal.Of.ORDER, once, TargetsJson.encodeToString(FamilyOrder.serializer(), order))
        }
        val ask = FamilyAsk(device.id, me().id, FamilyWire.ORDER, once, back, emptyList())
        val passed = when (val answer = inPieces(ask, parts)) {
            is HomeAnswer.No ->
                return Said.No(if (answer.httpCode == FamilyNos.HTTP_TOO_LARGE) FamilyNos.TOO_MUCH else answer)
            is HomeAnswer.Ok -> answer.value
        }
        val answer = passed.answer
        if (passed.how != FamilyPassed.How.ANSWERED || answer == null) return Said.No(notPassed(passed.how))
        if (answer.once.isNotEmpty()) view.once = answer.once
        view.heardAtMs = elapsed()
        if (answer.no == FamilyNo.TOO_LATE.name) return Said.TooLate
        if (answer.no == FamilyNo.NOT_UNDERSTOOD.name) return Said.No(FamilyNos.TOO_OLD_THERE)
        val done = withContext(working) {
            seal.read(FamilySeal.Of.ANSWER, SealedState(back, answer.parts), FamilyDone.serializer())
        }
        return if (done == null) Said.No(FamilyNos.DOES_NOT_KNOW_US) else Said.Done(done)
    }

    private suspend fun inPieces(ask: FamilyAsk, parts: List<String>): HomeAnswer<FamilyPassed> {
        val requests = parts.inRequests()
        if (requests.size == 1) return relay.ask(ask.copy(parts = parts))
        val letter = FamilyNumbers.unasked()
        requests.forEachIndexed { index, some ->
            val answer = relay.ask(ask.copy(parts = some, piece = Piece(letter, index, requests.size)))
            val goesOn = (answer as? HomeAnswer.Ok)?.value?.how == FamilyPassed.How.MORE
            if (!goesOn) return answer
        }
        return HomeAnswer.Ok(FamilyPassed(FamilyPassed.How.NOT_FETCHED))
    }

    private fun notPassed(how: FamilyPassed.How): HomeAnswer.No = when (how) {
        FamilyPassed.How.ASLEEP, FamilyPassed.How.NOT_FETCHED, FamilyPassed.How.MORE -> FamilyNos.ASLEEP
        FamilyPassed.How.BUSY -> FamilyNos.BUSY
        FamilyPassed.How.UNANSWERED, FamilyPassed.How.ANSWERED -> FamilyNos.NO_ANSWER
    }

    private companion object {
        const val NO_NUMBER_YET = "none"
    }
}

internal fun <T> FamilySeal.read(what: FamilySeal.Of, sealed: SealedState, serializer: KSerializer<T>): T? = try {
    open(what, sealed.once, sealed.parts)?.let { TargetsJson.decodeFromString(serializer, it) }
} catch (_: SerializationException) {
    Diag.warn("family", "dewidebug what a device told is of a version this phone cannot read")
    null
}

/** The rows there now, for a phone that [held] others. Null when it has to look. */
internal fun FamilyDone.rowsAfter(held: FamilyRows?): FamilyRows? {
    val made = change?.takeIf { it.since == held?.revision }?.appliedTo(held?.entries.orEmpty())
    return rows
        ?: made?.let { FamilyRows(now.state.revision, it) }
        ?: held?.takeIf { it.revision == now.state.revision }
}
