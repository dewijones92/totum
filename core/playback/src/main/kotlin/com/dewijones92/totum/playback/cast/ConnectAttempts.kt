package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.CastControl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

internal class ConnectAttempts(
    private val scope: CoroutineScope,
    private val onMain: (() -> Unit) -> Unit,
) {
    private class Attempt(val name: String)

    private val wanted = AtomicReference<Attempt?>()

    fun begin(name: String, control: CastControl, onReached: () -> Unit, onFailed: (why: String) -> Unit) {
        abandon("\"$name\" was chosen")
        val mine = Attempt(name)
        wanted.set(mine)
        val limit = scope.launch { endWhenTooSlow(mine, onFailed) }
        scope.launch {
            val refusal = refusalOf(name, control)
            withContext(NonCancellable) {
                val taken = CompletableDeferred<Boolean>()
                onMain {
                    limit.cancel()
                    taken.complete(settle(mine, refusal, onReached, onFailed))
                }
                if (!taken.await()) runCatching { control.release() }
            }
        }
    }

    fun abandon(why: String) {
        val old = wanted.getAndSet(null) ?: return
        Diag.log(TAG, "dewidebug nearby connect to \"${old.name}\" given up before it finished: $why")
    }

    private suspend fun endWhenTooSlow(mine: Attempt, onFailed: (why: String) -> Unit) {
        delay(LIMIT_MS)
        onMain {
            if (wanted.compareAndSet(mine, null)) {
                Diag.warn(TAG, "dewidebug nearby \"${mine.name}\" has not answered in $LIMIT_MS ms: no longer tried")
                onFailed("it did not answer within ${LIMIT_MS / MS_PER_SECOND} seconds. Tap it to try again.")
            }
        }
    }

    private fun settle(
        mine: Attempt,
        refusal: String?,
        onReached: () -> Unit,
        onFailed: (why: String) -> Unit,
    ): Boolean {
        if (!wanted.compareAndSet(mine, null)) {
            Diag.log(
                TAG,
                "dewidebug nearby \"${mine.name}\" answered too late (${refusal ?: "reachable"}): " +
                    "the attempt was given up or had ended, so nothing changes and it is let go",
            )
            return false
        }
        if (refusal == null) onReached() else onFailed(refusal)
        return refusal == null
    }

    private suspend fun refusalOf(name: String, control: CastControl): String? {
        val reachable = runCatching { control.reachable() }.getOrElse { err ->
            Diag.warn(TAG, "dewidebug nearby reachable() threw for \"$name\": ${err.message}", err)
            false
        }
        if (reachable) return null
        val why = control.whyUnreachable ?: "could not reach $name"
        Diag.warn(TAG, "dewidebug nearby connect failed for \"$name\": $why")
        return why
    }

    private companion object {
        const val TAG = "nearby-cast"
        const val LIMIT_MS = 30_000L
        const val MS_PER_SECOND = 1_000L
    }
}
