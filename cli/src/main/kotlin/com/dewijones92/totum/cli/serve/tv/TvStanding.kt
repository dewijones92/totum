package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.common.Diag
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

internal sealed interface Standing {
    data class LetIn(val mark: String) : Standing

    data object TakenBack : Standing

    data class NotKnown(val why: String) : Standing
}

internal fun interface TvStanding {
    fun of(tv: String): Standing
}

internal class TotumAuthStanding(
    base: String,
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(ANSWERS_WITHIN_S, TimeUnit.SECONDS).build(),
) : TvStanding {
    private val address = base.toHttpUrlOrNull()

    override fun of(tv: String): Standing {
        val at = address ?: return Standing.NotKnown("$ADDRESS is no http address")
        return asked(at.newBuilder().addPathSegment("standing").addQueryParameter("tv", tv).build())
    }

    private fun asked(url: HttpUrl): Standing = try {
        http.newCall(Request.Builder().url(url).build()).execute().use { answer ->
            val mark = answer.body.string()
            when {
                answer.code == GONE -> Standing.TakenBack
                answer.isSuccessful && mark.isNotBlank() -> Standing.LetIn(mark)
                else -> Standing.NotKnown("the sign-in service answered ${answer.code}")
            }
        }
    } catch (e: IOException) {
        Standing.NotKnown("${e.javaClass.simpleName}: ${e.message}")
    }

    companion object {
        const val ADDRESS = "TOTUM_AUTH_URL"
        private const val GONE = 404
        private const val ANSWERS_WITHIN_S = 5L

        fun fromEnv(env: (String) -> String? = System::getenv) =
            TotumAuthStanding(env(ADDRESS)?.ifBlank { null } ?: "http://totum-auth:8097")
    }
}

/**
 * The gate is asked when a call begins, and a stream can last for hours. So this asks again while calls run, and ends
 * them when the TV's token was taken back or replaced, or when nobody can say for a minute.
 */
internal class TvWatch(
    private val tvs: FarTvs,
    private val door: TvDoor,
    private val standing: TvStanding,
    private val onTakenBack: (String) -> Unit,
) {
    private val marks = HashMap<String, String>()
    private val unknownSince = HashMap<String, Long>()

    fun look() = (tvs.known().map { it.id } + door.tvsInside()).distinct().forEach(::lookAt)

    private fun lookAt(tv: String) {
        when (val now = standing.of(tv)) {
            is Standing.LetIn -> {
                unknownSince -= tv
                val before = marks.put(tv, now.mark)
                if (before != null && before != now.mark) door.cutAll(tv, "it was let in anew, with another token")
            }
            Standing.TakenBack -> {
                unknownSince -= tv
                marks -= tv
                door.cutAll(tv, "its token was taken back")
                if (tvs.forget(tv)) {
                    Diag.warn(FarTvs.TAG, "dewidebug $tv is no longer let in, so it is no place to play any more")
                    onTakenBack(tv)
                }
            }
            is Standing.NotKnown -> notKnown(tv, now.why)
        }
    }

    private fun notKnown(tv: String, why: String) {
        val now = tvs.clock()
        val since = unknownSince.getOrPut(tv) {
            Diag.warn(FarTvs.TAG, "dewidebug whether $tv is still let in is not known: $why")
            now
        }
        if (now - since < DOUBT_MS) return
        unknownSince -= tv
        door.cutAll(tv, "nobody could say for ${DOUBT_MS / MS_PER_S}s whether it is still let in ($why)")
    }

    companion object {
        const val EVERY_MS = 15_000L
        const val DOUBT_MS = 45_000L
        private const val MS_PER_S = 1_000L
    }
}
