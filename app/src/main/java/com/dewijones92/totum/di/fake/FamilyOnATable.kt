package com.dewijones92.totum.di.fake

import com.dewijones92.totum.data.family.FamilyAnswer
import com.dewijones92.totum.data.family.FamilyAsk
import com.dewijones92.totum.data.family.FamilyHeard
import com.dewijones92.totum.data.family.FamilyListen
import com.dewijones92.totum.data.family.FamilyLook
import com.dewijones92.totum.data.family.FamilyOk
import com.dewijones92.totum.data.family.FamilyPassed
import com.dewijones92.totum.data.family.FamilyRelayApi
import com.dewijones92.totum.data.family.FamilySight
import com.dewijones92.totum.data.family.FamilySights
import com.dewijones92.totum.data.family.FamilyTold
import com.dewijones92.totum.data.family.PassedAsk
import com.dewijones92.totum.data.family.SealedState
import com.dewijones92.totum.data.home.HomeAnswer
import kotlinx.coroutines.delay

/** In the place of the home server between a phone and one device: what is put down here is picked up there. */
class FamilyOnATable : FamilyRelayApi {
    private val asks = mutableListOf<PassedAsk>()
    private val answers = mutableMapOf<String, FamilyAnswer>()
    private var given = 0
    private var once = ""
    private var now: SealedState? = null
    private var rows: SealedState? = null

    /** How often the device asked whether there is something for it. */
    var listened: Int = 0
        private set

    override suspend fun ask(ask: FamilyAsk): HomeAnswer<FamilyPassed> {
        val id = synchronized(this) { "ask-${given++}".also { asks += PassedAsk(it, ask) } }
        repeat(MOST_LOOKS) {
            val answer = synchronized(this) { answers.remove(id) }
            if (answer != null) return HomeAnswer.Ok(FamilyPassed(FamilyPassed.How.ANSWERED, answer))
            delay(STEP_MS)
        }
        synchronized(this) { asks.removeAll { it.id == id } }
        return HomeAnswer.Ok(FamilyPassed(FamilyPassed.How.NOT_FETCHED))
    }

    override suspend fun listen(listen: FamilyListen): HomeAnswer<FamilyHeard> {
        synchronized(this) {
            listened++
            once = listen.once
        }
        var waited = 0L
        while (waited < listen.waitMs && synchronized(this) { asks.isEmpty() }) {
            delay(STEP_MS)
            waited += STEP_MS
        }
        return synchronized(this) {
            val passed = asks.toList()
            asks.clear()
            HomeAnswer.Ok(FamilyHeard(passed, watched = true, holdsState = now != null))
        }
    }

    override suspend fun answer(answer: FamilyAnswer): HomeAnswer<FamilyOk> = synchronized(this) {
        answers[answer.ask] = answer
        HomeAnswer.Ok(FamilyOk())
    }

    override suspend fun tell(told: FamilyTold): HomeAnswer<FamilyOk> = synchronized(this) {
        now = told.now
        rows = told.rows ?: rows
        HomeAnswer.Ok(FamilyOk())
    }

    override suspend fun look(look: FamilyLook): HomeAnswer<FamilySights> = synchronized(this) {
        HomeAnswer.Ok(
            FamilySights(
                look.devices.map { asked ->
                    val sent = rows?.takeIf { it.mark != asked.holds }
                    val heardAgoMs = if (listened > 0) 0L else null
                    FamilySight(asked.device, heardAgoMs, once = once, now = now, rows = sent)
                },
            ),
        )
    }

    private companion object {
        const val STEP_MS = 50L
        const val MOST_LOOKS = 100
    }
}
