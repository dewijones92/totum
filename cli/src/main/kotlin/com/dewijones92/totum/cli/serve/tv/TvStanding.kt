package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.playback.cast.tv.TvStay
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

internal sealed interface Standing {
    data class LetIn(val mark: String, val stay: TvStay) : Standing

    /** Only what the gate itself says is over counts as over: the Pi deletes a queue on it. */
    data object Over : Standing

    data class NotKnown(val why: String) : Standing
}

internal fun interface TvStanding {
    fun of(tv: String): Standing
}

internal class TotumAuthStanding(
    base: String,
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(ANSWERS_WITHIN_S, TimeUnit.SECONDS).build(),
    private val clock: () -> Long = System::currentTimeMillis,
) : TvStanding {
    @Serializable
    private data class Said(
        val mark: String? = null,
        val stay: String? = null,
        val leftS: Long? = null,
        val over: Boolean = false,
    )

    private val address = base.toHttpUrlOrNull()

    override fun of(tv: String): Standing {
        val at = address ?: return Standing.NotKnown("$ADDRESS is no http address")
        return asked(at.newBuilder().addPathSegment("standing").addQueryParameter("tv", tv).build())
    }

    private fun asked(url: HttpUrl): Standing = try {
        http.newCall(Request.Builder().url(url).build()).execute().use { answer ->
            val knows = answer.isSuccessful || answer.code == GONE
            val said = if (knows) TargetsJson.decodeFromString(Said.serializer(), answer.body.string()) else null
            val mark = said?.mark?.takeIf(IS_A_MARK::matches)
            when {
                said?.over == true && answer.code == GONE -> Standing.Over
                mark != null && answer.isSuccessful ->
                    Standing.LetIn(mark, TvStay.of(said.stay, said.leftS, clock()))
                else -> Standing.NotKnown("the sign-in service answered ${answer.code}")
            }
        }
    } catch (e: IOException) {
        Standing.NotKnown("${e.javaClass.simpleName}: ${e.message}")
    } catch (e: SerializationException) {
        Standing.NotKnown("the sign-in service said something else: ${e.javaClass.simpleName}")
    }

    companion object {
        const val ADDRESS = "TOTUM_AUTH_URL"
        private const val GONE = 410
        private val IS_A_MARK = Regex("[0-9a-f]{1,64}")
        private const val ANSWERS_WITHIN_S = 5L

        fun fromEnv(env: (String) -> String? = System::getenv) =
            TotumAuthStanding(env(ADDRESS)?.ifBlank { null } ?: "http://totum-auth:8097")
    }
}

/** The queues that are kept for far TVs, each under [FarTv.keptAs]. */
internal interface TvQueues {
    fun saved(): Set<String>

    fun end(keptAs: String, why: String)
}

/**
 * The gate is asked when a call begins, and a stream can last for hours. So this asks again while calls run, and ends
 * them when the TV's token was taken back or replaced or its visit is over, or when nobody can say for a minute.
 */
internal class TvWatch(
    private val tvs: FarTvs,
    private val door: TvDoor,
    private val standing: TvStanding,
    private val queues: TvQueues,
) {
    private val unknownSince = HashMap<String, Long>()

    fun look() {
        (tvs.called() + door.tvsInside()).distinct().forEach { lookAt(it) }
        queues.saved().forEach(::lookAtQueue)
    }

    /** One look at a time, so that no older answer comes after a newer one. [asks] is the call that is not ended. */
    @Synchronized
    fun lookAt(tv: String, asks: Thread? = null) {
        when (val now = standing.of(tv)) {
            is Standing.LetIn -> {
                unknownSince -= tv
                letIn(tv, now, asks)
            }
            Standing.Over -> {
                unknownSince -= tv
                door.cutAll(tv, "its token was taken back, or its visit is over", asks)
                val keptAs = tvs.forget(tv) ?: return
                Diag.warn(FarTvs.TAG, "dewidebug $tv is no longer let in, so it is no place to play any more")
                queues.end(keptAs, "it is no longer let in")
            }
            is Standing.NotKnown -> notKnown(tv, now.why, asks)
        }
    }

    private fun letIn(tv: String, now: Standing.LetIn, asks: Thread?) {
        val before = tvs.markOf(tv)
        if (before == now.mark || tv !in tvs.called()) return
        if (before != null) door.cutAll(tv, "it was let in anew, with another token", asks)
        val over = tvs.letIn(tv, now.mark, isMine = now.stay == TvStay.Mine)
        Diag.log(FarTvs.TAG, "dewidebug $tv is let in: ${now.stay} [an earlier stay ended=${over != null}]")
        if (over != null) queues.end(over, "that stay is over, and another one began")
    }

    /** One that nothing points to any more: the Pi stopped between the end of a stay and the end of its queue. */
    @Synchronized
    private fun lookAtQueue(keptAs: String) {
        val tv = FarTvs.ownerOf(keptAs) ?: return
        val known = tvs.known().firstOrNull { it.id == tv }
        if (known?.keptAs == keptAs) return
        if (known != null || standing.of(tv) == Standing.Over) queues.end(keptAs, "its stay ended a while ago")
    }

    private fun notKnown(tv: String, why: String, asks: Thread?) {
        val now = tvs.clock()
        val since = unknownSince.getOrPut(tv) {
            Diag.warn(FarTvs.TAG, "dewidebug whether $tv is still let in is not known: $why")
            now
        }
        if (now - since < DOUBT_MS) return
        unknownSince -= tv
        door.cutAll(tv, "nobody could say for ${DOUBT_MS / MS_PER_S}s whether it is still let in ($why)", asks)
    }

    companion object {
        const val EVERY_MS = 15_000L
        const val DOUBT_MS = 45_000L
        private const val MS_PER_S = 1_000L
    }
}
