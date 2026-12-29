package com.dewijones92.totum.data.update

/** How a new APK is put together: one step after the other, from the installed APK or from the release. */
internal data class UpdatePlan(val steps: List<Step>) {
    sealed interface Step {
        val from: Long
        val bytes: Long

        /** What is left of it when [done] bytes of it are there. */
        fun after(done: Long): Step

        data class Here(override val from: Long, override val bytes: Long) : Step {
            override fun after(done: Long) = Here(from + done, bytes - done)
        }

        data class Fetch(override val from: Long, override val bytes: Long) : Step {
            override fun after(done: Long) = Fetch(from + done, bytes - done)
        }
    }

    val size: Long get() = steps.sumOf { it.bytes }
    val requests: Int get() = steps.count { it is Step.Fetch }
    val toFetch: Long get() = steps.filterIsInstance<Step.Fetch>().sumOf { it.bytes }
}

private data class Kept(val at: Long, val from: Long, val bytes: Long) {
    val end: Long get() = at + bytes
}

/**
 * Whatever has the same name, checksum and sizes in both is taken from the installed one. Less than [worthAStop] bytes
 * in a row are fetched with what is around them, because every stop is one more request.
 */
internal fun planFor(installed: ApkContents, wanted: ApkContents, worthAStop: Long = WORTH_A_STOP): UpdatePlan {
    val here = installed.entries.associateBy { it.content }
    val kept = wanted.entries.mapNotNull { new -> here[new.content]?.let { keptOf(it, new) } }
    val stretches = buildList<MutableList<Kept>> {
        for (one in kept) {
            if (lastOrNull()?.last()?.end == one.at) last().add(one) else add(mutableListOf(one))
        }
    }.filter { stretch -> stretch.sumOf { it.bytes } >= worthAStop }
    val steps = buildList<UpdatePlan.Step> {
        var at = 0L
        for (one in stretches.flatten()) {
            if (one.at > at) add(UpdatePlan.Step.Fetch(at, one.at - at))
            val before = lastOrNull()
            if (before is UpdatePlan.Step.Here && before.from + before.bytes == one.from) {
                set(lastIndex, before.copy(bytes = before.bytes + one.bytes))
            } else {
                add(UpdatePlan.Step.Here(one.from, one.bytes))
            }
            at = one.end
        }
        if (at < wanted.size) add(UpdatePlan.Step.Fetch(at, wanted.size - at))
    }
    return UpdatePlan(steps)
}

/** The header goes along when it is as long and says the same. If not, only the packed bytes, which come last. */
private fun keptOf(old: ApkEntry, new: ApkEntry): Kept? {
    val whole = old.until - old.from == new.until - new.from && old.header == new.header
    val bytes = when {
        whole -> new.until - new.from
        old.header.saysMoreAfterTheBytes || new.header.saysMoreAfterTheBytes -> return null
        else -> new.content.packed
    }
    return Kept(new.until - bytes, old.until - bytes, bytes).takeIf { bytes > 0 }
}

private const val WORTH_A_STOP = 64 * 1024L
