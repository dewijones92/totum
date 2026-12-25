package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

public class HomeJobList(private val api: HomeJobsApi) {
    private class Ask(val order: Long, val since: String)

    private sealed interface Taken {
        class Whole(val list: HomeJobs) : Taken
        data object Older : Taken
        data object DoesNotJoin : Taken
    }

    private val lock = Mutex()
    private var jobs: Map<String, HomeJob> = emptyMap()
    private var number: JobListNumber? = null
    private var asks = 0L
    private var shownAsk = 0L

    public suspend fun <T : Any> read(show: suspend (HomeJobs) -> T): HomeAnswer<T?> =
        read(whole = false, show) ?: read(whole = true, show) ?: HomeAnswer.No(HomePiCall.MADE_NO_SENSE)

    private suspend fun <T : Any> read(whole: Boolean, show: suspend (HomeJobs) -> T): HomeAnswer<T?>? {
        val ask = lock.withLock { Ask(++asks, number?.takeUnless { whole }?.text ?: JobListNumber.NONE_HELD) }
        return when (val answer = api.jobs(ask.since)) {
            is HomeAnswer.No -> answer
            is HomeAnswer.Ok -> lock.withLock {
                when (val taken = take(ask, answer.value)) {
                    is Taken.Whole -> HomeAnswer.Ok(show(taken.list))
                    Taken.Older -> HomeAnswer.Ok(null)
                    Taken.DoesNotJoin -> null
                }
            }
        }
    }

    private fun take(ask: Ask, answer: HomeJobs): Taken {
        val held = number
        val given = JobListNumber.of(answer.listNumber)
        val from = JobListNumber.of(answer.changesSince)
        val facts = "[asked with ${ask.since.ifEmpty { "no number" }}, given ${answer.listNumber}, " +
            "changes since ${answer.changesSince}, held ${held?.text}]"
        if (isOlder(ask, given, held)) {
            Diag.log("home", "dewidebug an older answer about the jobs at home landed late and is not shown $facts")
            return Taken.Older
        }
        if (answer.changesSince != null && !joins(given, from, held)) {
            Diag.warn("home", "dewidebug the changes home sent do not join the list held here, not used $facts")
            return Taken.DoesNotJoin
        }
        val changed = answer.jobs.associateBy { it.id }
        jobs = if (answer.changesSince == null) changed else jobs - answer.gone.toSet() - changed.keys + changed
        number = given
        shownAsk = maxOf(shownAsk, ask.order)
        return Taken.Whole(answer.copy(jobs = jobs.values.toList()))
    }

    private fun isOlder(ask: Ask, given: JobListNumber?, held: JobListNumber?): Boolean = when {
        given == null || held == null || given.list != held.list -> ask.order < shownAsk
        given.at == held.at -> ask.order < shownAsk
        else -> given.at < held.at
    }

    private fun joins(given: JobListNumber?, from: JobListNumber?, held: JobListNumber?): Boolean =
        given != null && from != null && held != null &&
            given.list == held.list && from.list == held.list && from.at <= held.at
}
