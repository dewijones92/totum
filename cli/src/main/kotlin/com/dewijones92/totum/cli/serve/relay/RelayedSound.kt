package com.dewijones92.totum.cli.serve.relay

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sizeText
import java.io.IOException

private val RELAY_TOKEN = Regex("""/y/[0-9a-f]{32}""")

internal fun String.withoutRelayTokens(): String = replace(RELAY_TOKEN, "/y/***")

internal class SourceRefused(val status: Int) : IOException("the source refused with $status")

internal class CannotJoin(why: String) : IOException(why)

internal class SoundCut(val why: String, val heard: Boolean)

/** What the relay knows of one sound: what its source promised, what was passed on, and whether it broke off. */
internal class RelayedSound(
    private val label: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val mayAskAgain: () -> Boolean = { true },
) {
    private class Break(val at: Long, val total: Long, val source: SourceAnswer? = null)

    private var lastReader: Any? = null
    private var passedSinceBreak = 0L
    private var tries = 0
    private var heals = 0
    private var healsAfterLittle = 0
    private var failingSince: Long? = null
    private var mending: Break? = null
    private var broke: Break? = null
    private var refusal: SourceRefused? = null
    private var refusedAt = 0L
    private var leftToThePlayer = false

    @get:Synchronized
    var untouched = true
        private set

    @Synchronized
    fun begins(reader: Any) {
        lastReader = reader
    }

    @Synchronized
    fun passed(reader: Any, bytes: Int) {
        untouched = false
        lastReader = reader
        broke = null
        failingSince = null
        mending?.let { log("healed at byte ${it.at} of ${it.total}: the source goes on from there [$healsSoFar]") }
        mending = null
        passedSinceBreak += bytes
        if (passedSinceBreak >= REAL_PROGRESS_BYTES) tries = 0
    }

    fun healOrGiveUp(reader: Any, at: Long, total: Long, cause: IOException, source: SourceAnswer? = null) {
        val wait = synchronized(this) { waitBeforeAsking(reader, Break(at, total, source), cause) }
        sleep(wait)
    }

    private fun waitBeforeAsking(reader: Any, here: Break, cause: IOException): Long {
        val since = failingSince ?: clock().also { failingSince = it }
        val why = whyNotAgain(cause, clock() - since)
        val seen = "at byte ${here.at} of ${here.total}, ${here.total - here.at} still owed " +
            "(${cause.javaClass.simpleName}) " +
            "[tries=$tries $healsSoFar failingFor=${clock() - since}ms passedSinceTheLastBreak=$passedSinceBreak]"
        if (why != null) {
            if (cause is SourceRefused) refused(cause)
            if (lastReader === reader) broke = here
            warn("the source broke off $seen; not asked again: $why [counted=${broke != null}]")
            throw IOException("the source of this sound broke off", cause)
        }
        val wait = FIRST_WAIT_MS shl tries
        tries++
        heals++
        if (passedSinceBreak < FREE_HEAL_BYTES) healsAfterLittle++
        passedSinceBreak = 0
        mending = here
        log("the source broke off $seen; asked for the rest in ${wait}ms")
        return wait
    }

    private val healsSoFar get() = "heals=$heals afterLittle=$healsAfterLittle"

    private fun whyNotAgain(cause: IOException, failingForMs: Long): String? = when {
        cause is SourceRefused -> "it refused with ${cause.status}"
        cause is CannotJoin -> cause.message
        tries >= TRIES_IN_A_ROW -> "$tries tries in a row did not help"
        healsAfterLittle >= HEALS_AFTER_LITTLE && passedSinceBreak < FREE_HEAL_BYTES ->
            "it broke off $healsAfterLittle times already with little sound in between"
        failingForMs > HEAL_FOR_MS -> "it has not answered for ${failingForMs}ms"
        !mayAskAgain() -> "YouTube is being left alone"
        else -> null
    }

    /** A player that asks by itself for the rest of a sound that broke off gets it only from the very same file. */
    @Synchronized
    fun whyNotTheRest(answer: SourceAnswer, askedFrom: Long?): CannotJoin? {
        val here = broke?.takeIf { it.at == askedFrom } ?: return null
        val wrong = answer.whyNotTheRestOf(here.source ?: return null, here.at)
        if (wrong == null) joins(answer, here.at, "the player")
        if (wrong !is CannotJoin) return null
        warn("the player asked for the rest from byte $askedFrom itself, and is not given it: ${wrong.message}")
        return wrong
    }

    fun joins(rest: SourceAnswer, at: Long, asker: String) =
        log("the rest from byte $at, asked for by $asker, is joined on [joinedOn=${rest.joinedOn}]")

    @Synchronized
    fun refused(by: SourceRefused) {
        refusal = by
        refusedAt = clock()
    }

    @Synchronized
    fun standingRefusal(): Int? = refusal?.takeIf { clock() - refusedAt < REFUSED_FOR_MS }?.status

    @Synchronized
    fun leaveToThePlayer(why: String) {
        leftToThePlayer = true
        log("the player asks the source itself, as if there were no relay, and no end of it is called cut off: $why")
    }

    fun cannotPlay(why: String) = warn("it cannot play, as the player may not ask the source itself: $why")

    @Synchronized
    fun cutShort(): SoundCut? {
        val at = broke ?: return null
        val owed = at.total - at.at
        val cut = !leftToThePlayer && owed >= WORTH_MISSING_BYTES
        log(
            "the sound ended after its source broke off: ${if (cut) "cut off" else "counted as finished"} " +
                "[promised=${at.total} passedTo=${at.at} owed=$owed smallestCounted=$WORTH_MISSING_BYTES " +
                "leftToThePlayer=$leftToThePlayer anythingPassedOn=${!untouched}]",
        )
        if (!cut) return null
        return SoundCut(
            "the sound broke off before its end (${at.at / KB} of ${sizeText(at.total / KB, "KB")} came)",
            heard = !untouched,
        )
    }

    private fun log(what: String) = Diag.log("sound", "dewidebug $label: $what")

    private fun warn(what: String) = Diag.warn("sound", "dewidebug $label: $what")

    companion object {
        const val TRIES_IN_A_ROW = 3
        const val HEALS_AFTER_LITTLE = 10
        const val FIRST_WAIT_MS = 1_000L
        const val HEAL_FOR_MS = 15_000L
        const val REAL_PROGRESS_BYTES = 256L * 1024
        const val FREE_HEAL_BYTES = 1024L * 1024
        const val WORTH_MISSING_BYTES = 64L * 1024
        const val REFUSED_FOR_MS = 60_000L
        private const val KB = 1024
    }
}
