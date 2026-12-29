package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.common.Diag

/** Keeps far TVs from using up the threads of `totum serve`: how many at once, and how many calls each. */
internal class TvDoor {
    enum class Kind(val most: Int) { POLL(1), STREAM(2), OTHER(2) }

    sealed interface Entry {
        class In(private val call: Call) : Entry {
            fun leave() = call.leave()
        }

        data class Refused(val why: String) : Entry
    }

    inner class Call(val tv: String, val kind: Kind) {
        val thread: Thread = Thread.currentThread()
        private var over = false
        private var isCut = false

        fun leave() {
            synchronized(this) {
                over = true
                if (isCut) Thread.interrupted()
            }
            synchronized(this@TvDoor) { inside -= this }
        }

        @Synchronized
        fun cut(): Boolean {
            if (over || isCut) return false
            isCut = true
            thread.interrupt()
            return true
        }

        val goesOn: Boolean
            @Synchronized get() = !isCut
    }

    private val inside = mutableListOf<Call>()

    @Synchronized
    fun enter(tv: String, kind: Kind): Entry {
        val own = inside.filter { it.tv == tv }
        val refusal = when {
            own.isEmpty() && inside.map { it.tv }.distinct().size >= MOST_TVS -> "$MOST_TVS other TVs are here"
            own.size >= MOST_CALLS -> "${own.size} of its calls still run"
            else -> null
        }
        if (refusal != null) {
            Diag.warn(TAG, "dewidebug $tv is not let in for a $kind call: $refusal")
            return Entry.Refused(refusal)
        }
        val alike = own.filter { it.kind == kind && it.goesOn }
        alike.dropLast(kind.most - 1).forEach {
            Diag.log(TAG, "dewidebug $tv: a newer $kind call takes the place of an older one [running=${alike.size}]")
            it.cut()
        }
        return Entry.In(Call(tv, kind).also { inside += it })
    }

    @Synchronized
    fun cutAll(tv: String, why: String, besides: Thread? = null) {
        val cut = inside.filter { it.tv == tv && it.thread !== besides }.count { it.cut() }
        if (cut > 0) Diag.warn(TAG, "dewidebug $tv: $cut running call(s) ended, because $why")
    }

    @Synchronized
    fun tvsInside(): Set<String> = inside.mapTo(mutableSetOf()) { it.tv }

    companion object {
        private const val TAG = "far-tv"
        const val MOST_TVS = 4
        const val MOST_CALLS = 8
        const val MOST_THREADS = MOST_TVS * MOST_CALLS
    }
}
