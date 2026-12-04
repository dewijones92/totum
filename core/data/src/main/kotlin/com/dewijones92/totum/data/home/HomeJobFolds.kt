package com.dewijones92.totum.data.home

import com.dewijones92.totum.domain.JellyfinIds

public object HomeJobFolds {

    public fun rows(jobs: Collection<HomeJob>): List<HomeJob> {
        val byFile = jobs.filter { it.fileKey != null }.groupBy { it.fileKey }
        return jobs.mapNotNull { job ->
            val group = job.fileKey?.let(byFile::getValue)
            if (group == null || group.size == 1) return@mapNotNull job
            val holder = holderOf(group)
            if (job.id != holder.id) return@mapNotNull null
            val nicer = group.firstOrNull { it.id != holder.id && it.id.startsWith(JellyfinIds.PREFIX) }
            nicer?.let { holder.withTitleOf(it) } ?: holder
        }
    }

    public fun siblingsOf(job: HomeJob, jobs: Collection<HomeJob>): List<HomeJob> {
        val key = job.fileKey ?: return emptyList()
        return jobs.filter { it.fileKey == key && it.id != job.id }
    }

    public fun describe(jobs: Collection<HomeJob>): String? {
        val shown = rows(jobs)
        if (shown.size == jobs.size) return null
        val folded = jobs.filter { it.fileKey != null }.groupBy { it.fileKey }.values
            .filter { it.size > 1 }
            .joinToString("; ") { group -> group.joinToString(" + ") { it.id } }
        return "${jobs.size} job(s) shown as ${shown.size} row(s); one file each: $folded"
    }

    private fun holderOf(group: List<HomeJob>): HomeJob =
        group.firstOrNull { !it.id.startsWith(JellyfinIds.PREFIX) } ?: group.first()

    private fun HomeJob.withTitleOf(nicer: HomeJob): HomeJob = copy(
        item = item.copy(
            title = nicer.item.title,
            author = nicer.item.author,
            thumbnailUrl = item.thumbnailUrl ?: nicer.item.thumbnailUrl,
        ),
    )
}
