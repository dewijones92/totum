package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.cli.serve.cast.PiScreens
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.playback.cast.Screen
import com.dewijones92.totum.playback.cast.ScreenHost
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.ScreenListeners
import com.dewijones92.totum.playback.cast.ScreenWords
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

@Serializable
internal data class FarTv(val id: String, val name: String)

/** The Totum TVs that call the Pi over the internet (ADR 332). They stay listed while they are off. */
internal class FarTvs private constructor(
    private val file: File,
    link: ScreenLink,
    val clock: () -> Long,
) : PiScreens(
    link,
    ScreenListeners(
        link,
        TAG,
        ScreenWords(
            closed = "Totum TV was closed on the TV",
            silent = "the TV has not been heard from for ${GONE_AFTER_MS / MS_PER_MIN} minutes",
        ),
        clock,
        goneAfterMs = GONE_AFTER_MS,
    ),
    TAG,
    called = "far TVs",
) {
    constructor(
        file: File,
        clock: () -> Long = System::currentTimeMillis,
        pollWaitMs: Long = POLL_WAIT_MS,
    ) : this(file, ScreenLink(null, { ByteArray(0) }, clock, pollWaitMs, ScreenHost.PI), clock)

    private var kept: List<FarTv> = read()

    private val given = HashMap<String, List<String>>()

    @Synchronized
    fun known(): List<FarTv> = kept

    fun isHere(tv: String): Boolean = link.heardWithin(tv, HEARD_WITHIN_MS)

    @Synchronized
    override fun seen(present: List<Screen>) {
        val now = present.map { FarTv(it.id, it.name) }
        val all = kept.filter { old -> now.none { it.id == old.id } } + now
        if (all.toSet() != kept.toSet()) keep(all)
    }

    /** Its token opens nothing any more. A TV that is let in again says hello, and is known again. */
    @Synchronized
    fun forget(tv: String): Boolean {
        val was = kept.any { it.id == tv }
        given -= tv
        link.forget(tv)
        listeners.forget(tv)
        if (was) keep(kept.filter { it.id != tv })
        return was
    }

    /** From now on this TV may fetch it. It is told the path only: it knows the home server's address itself. */
    @Synchronized
    fun give(tv: String, address: String): String? {
        val path = "/c/" + address.substringAfter("/c/", "")
        val session = path.removePrefix("/c/").substringBefore('/')
        if (session.isEmpty()) return null
        given[tv] = (given[tv].orEmpty() - session + session).takeLast(MOST_SESSIONS)
        return path
    }

    @Synchronized
    fun isGiven(tv: String, session: String): Boolean = session in given[tv].orEmpty()

    private fun keep(tvs: List<FarTv>) {
        kept = tvs
        runCatching { file.writeTextReplacing(TargetsJson.encodeToString(serializer, tvs)) }
            .onFailure { Diag.warn(TAG, "dewidebug the list of ${tvs.size} far TV(s) was not saved", it) }
    }

    private fun read(): List<FarTv> {
        if (!file.exists()) return emptyList()
        return runCatching { TargetsJson.decodeFromString(serializer, file.readText()) }.getOrElse {
            Diag.warn(TAG, "dewidebug the list of far TVs is unreadable; each is known again when it calls", it)
            file.keepAsideUnreadable(TAG, "the list of far TVs could not be read")
            emptyList()
        }
    }

    companion object {
        const val TAG = "far-tv"
        const val POLL_WAIT_MS = 20_000L
        const val HEARD_WITHIN_MS = 45_000L
        const val GONE_AFTER_MS = 300_000L
        private const val MS_PER_MIN = 60_000L
        private const val MOST_SESSIONS = 4
        private val serializer = ListSerializer(FarTv.serializer())
    }
}
