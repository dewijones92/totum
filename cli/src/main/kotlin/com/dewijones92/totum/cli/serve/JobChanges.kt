package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.JobListNumber
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

internal class JobChanges(
    private val list: String = UUID.randomUUID().toString().take(LIST_CHARS),
    private val goneKept: Int = GONE_KEPT,
) {
    class Part(
        val all: List<HomeJob>,
        val jobs: List<HomeJob> = all,
        val number: String? = null,
        val changesSince: String? = null,
        val gone: List<String> = emptyList(),
    )

    private class Seen(val job: HomeJob, val at: Long)

    private val lock = Mutex()
    private val seen = LinkedHashMap<String, Seen>()
    private val gone = LinkedHashMap<String, Long>()
    private var at = 0L
    private var wholeBefore = 0L

    suspend fun since(held: String?, read: suspend () -> List<HomeJob>): Part {
        if (held == null) return Part(read())
        return lock.withLock {
            val all = read()
            note(all)
            partSince(JobListNumber.of(held), all)
        }
    }

    private fun note(jobs: List<HomeJob>) {
        val ids = jobs.mapTo(HashSet()) { it.id }
        val left = seen.keys.filter { it !in ids }
        val moved = jobs.drop(keptInPlace(jobs))
        if (left.isEmpty() && moved.isEmpty()) return
        at++
        left.forEach {
            seen.remove(it)
            gone[it] = at
        }
        moved.forEach {
            seen.remove(it.id)
            seen[it.id] = Seen(it, at)
            gone.remove(it.id)
        }
        while (gone.size > goneKept) {
            val oldest = gone.entries.first()
            wholeBefore = oldest.value
            gone.remove(oldest.key)
        }
    }

    private fun keptInPlace(jobs: List<HomeJob>): Int {
        val places = seen.keys.withIndex().associate { (place, id) -> id to place }
        var last = -1
        jobs.forEachIndexed { index, job ->
            val place = places[job.id] ?: return index
            if (place <= last || seen[job.id]?.job != job) return index
            last = place
        }
        return jobs.size
    }

    private fun partSince(held: JobListNumber?, all: List<HomeJob>): Part {
        val number = JobListNumber(list, at).text
        if (held == null || held.list != list || held.at !in wholeBefore..at) return Part(all, number = number)
        return Part(
            all,
            jobs = seen.values.filter { it.at > held.at }.map { it.job },
            number = number,
            changesSince = held.text,
            gone = gone.filterValues { it > held.at }.keys.toList(),
        )
    }

    private companion object {
        const val LIST_CHARS = 8
        const val GONE_KEPT = 500
    }
}
