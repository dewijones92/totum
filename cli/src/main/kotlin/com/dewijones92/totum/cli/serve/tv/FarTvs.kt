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

/**
 * [mark] is that of the token it was last let in with. [keptAs] is what its queue is kept under: each stay has its own,
 * so nothing of one stay can turn up in the next. Until the gate has said that it is let in, it has neither.
 */
@Serializable
internal data class FarTv(
    val id: String,
    val name: String,
    val mark: String? = null,
    val isMine: Boolean = false,
    val keptAs: String? = null,
)

/** The Totum TVs that call the Pi over the internet (ADR 332). They stay known while they are off. */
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

    init {
        link.onBye = { id, _ -> listeners.closed(id) }
        link.onNewTab = listeners::closed
    }

    private val given = HashMap<String, List<String>>()

    /** The ones that the gate said are let in. */
    @Synchronized
    fun known(): List<FarTv> = kept.filter { it.keptAs != null }

    @Synchronized
    fun called(): List<String> = kept.map { it.id }

    @Synchronized
    fun markOf(tv: String): String? = kept.firstOrNull { it.id == tv }?.mark

    fun isHere(tv: String): Boolean = link.heardWithin(tv, HEARD_WITHIN_MS)

    @Synchronized
    override fun seen(present: List<Screen>) {
        val now = present.map { here ->
            kept.firstOrNull { it.id == here.id }?.copy(name = here.name) ?: FarTv(here.id, here.name)
        }
        val all = kept.filter { old -> now.none { it.id == old.id } } + now
        if (all.toSet() != kept.toSet()) keep(all)
    }

    /**
     * The gate says that it is let in, by the token with this [mark]. Answers what the stay before this one kept its
     * queue under, when that stay is over. A person's own TV that is let in again as their own goes on with its queue.
     */
    @Synchronized
    fun letIn(tv: String, mark: String, isMine: Boolean): String? {
        val was = kept.firstOrNull { it.id == tv } ?: return null
        if (was.mark == mark && was.isMine == isMine) return null
        val goesOn = was.keptAs != null && (was.mark == mark || (was.isMine && isMine))
        val now = was.copy(mark = mark, isMine = isMine, keptAs = if (goesOn) was.keptAs else "$tv$BY_STAY$mark")
        val over = was.keptAs.takeUnless { goesOn }
        if (over != null) dropWhatItWasSent(tv)
        keep(kept.map { if (it.id == tv) now else it })
        onChanged()
        return over
    }

    /** Its token opens nothing any more. Answers what its queue was kept under. Let in again, it is a new TV. */
    @Synchronized
    fun forget(tv: String): String? {
        val was = kept.firstOrNull { it.id == tv }
        dropWhatItWasSent(tv)
        if (was != null) {
            keep(kept - was)
            onChanged()
        }
        return was?.keptAs
    }

    private fun dropWhatItWasSent(tv: String) {
        given -= tv
        link.forget(tv)
        listeners.forget(tv)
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
        private const val BY_STAY = '~'
        private const val MS_PER_MIN = 60_000L
        private const val MOST_SESSIONS = 4
        private val serializer = ListSerializer(FarTv.serializer())

        /** Whose queue it is, or null when it is no far TV's. */
        fun ownerOf(keptAs: String): String? =
            keptAs.takeIf { BY_STAY in it && it.startsWith("tv-") }?.substringBefore(BY_STAY)
    }
}
