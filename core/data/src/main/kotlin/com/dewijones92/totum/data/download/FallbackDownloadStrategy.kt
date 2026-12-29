package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.cause
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Tries [primary], and on a failure [shouldFallBack] recognises, tries [secondary] instead.
 *
 * The shape mirrors `FallbackSearchSource`, for the same reason: one path handles almost
 * everything, and a second exists for the cases the first cannot reach — here, the videos YouTube
 * serves to the signed-in app and refuses to yt-dlp. Norvale's members-only uploads sat in Dewi's
 * queue for days as "asking again cannot help", correctly, because nothing was ever going to ask
 * differently (report 0.1.346).
 *
 * **Only the primary's progress is forwarded while it is trying.** A download that reports 40% and
 * then restarts from zero under a different mechanism would read as a broken download; the states
 * before a failure are dropped, so the fallback's attempt is the only one anyone sees.
 */
public class FallbackDownloadStrategy(
    private val primary: DownloadStrategy,
    private val secondary: DownloadStrategy,
    /** What the second path is, for the log. */
    private val secondIs: String = "the app's own signed-in path",
    /** Whether this failure is one the second path could plausibly fix. */
    private val shouldFallBack: (DownloadState.Failed) -> Boolean,
) : DownloadStrategy {

    override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> =
        download(item, target, audioOnly, maxHeight = null)

    override fun download(
        item: PlayableItem,
        target: File,
        audioOnly: Boolean,
        maxHeight: Int?,
    ): Flow<DownloadState> = flow {
        var failure: DownloadState.Failed? = null
        primary.download(item, target, audioOnly, maxHeight).braked(item, target, audioOnly).collect { state ->
            if (state is DownloadState.Failed) failure = state else emit(state)
        }
        val refused = failure
        if (refused == null) return@flow
        if (!shouldFallBack(refused)) {
            emit(refused)
            return@flow
        }
        // Both sides named, because "it failed and then it worked" is otherwise indistinguishable
        // from a flaky connection, and the WHOLE point of this class is which path served it.
        Diag.log(
            "download",
            "\"${item.item.title}\" was refused (${refused.reason.take(REASON_CHARS)}) — " +
                "trying $secondIs",
        )
        val second = secondary.download(item, target, audioOnly, maxHeight).braked(item, target, audioOnly)
        second.flowOn(FirstRoute(refused)).collect { state ->
            emit(
                when (state) {
                    is DownloadState.Failed -> theOneThatDecides(item, refused, state)
                    is DownloadState.Downloading -> state.after(refused)
                    else -> state
                },
            )
        }
    }

    private fun DownloadState.Downloading.after(refused: DownloadState.Failed): DownloadState.Downloading {
        val file = came ?: return this
        return copy(came = file.copy(passedOver = listOf(refused.reason) + file.passedOver))
    }

    private fun theOneThatDecides(
        item: PlayableItem,
        refused: DownloadState.Failed,
        second: DownloadState.Failed,
    ): DownloadState.Failed {
        val passes = second.cause in CAUSES_THAT_PASS
        Diag.log(
            "download",
            "dewidebug \"${item.item.title}\" failed on both routes; the ${if (passes) "second" else "first"} " +
                "decides [first=${refused.cause} second=${second.cause}: ${second.reason.take(REASON_CHARS)}]",
        )
        if (passes) return second
        if (refused.cause == DownloadFailureCause.TOO_BIG_FOR_SOUND) return refused
        return refused.copy(
            reason = "${refused.reason.take(REASON_CHARS)} → ${second.reason}",
            knownCause = refused.cause,
        )
    }

    private companion object {
        const val REASON_CHARS = 80
        val CAUSES_THAT_PASS = setOf(
            DownloadFailureCause.NETWORK,
            DownloadFailureCause.OUT_OF_SPACE,
            DownloadFailureCause.TOLD_TO_WAIT,
            DownloadFailureCause.TOO_BIG_FOR_SOUND,
        )
    }
}

private class FirstRoute(val failed: DownloadState.Failed) : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<FirstRoute>
}

public suspend fun firstRouteWasToldToWait(): DownloadState.Failed? =
    currentCoroutineContext()[FirstRoute.Key]?.failed?.takeIf { it.cause == DownloadFailureCause.TOLD_TO_WAIT }
