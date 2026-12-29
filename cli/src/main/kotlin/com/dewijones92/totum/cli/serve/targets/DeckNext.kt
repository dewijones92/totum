package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.isStill
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

internal class EarlyLookUp(
    val itemId: String,
    val picture: Boolean,
    val beganAtMs: Long,
    val result: Deferred<Result<Pair<TargetStream?, String?>>>,
) {
    @Volatile var failed: Boolean = false
}

/** What the queue would play if the item that is on ended now. */
internal class Following(
    val item: PlayableItem,
    val picture: Boolean,
    val requestFor: (TargetStream) -> PlayRequest,
)

/**
 * In the last part of an item, looks up the one that follows and has the player make it ready. The deck is asked anew
 * at each look what follows, so whatever it decides late is obeyed. Called with the deck locked.
 */
internal class DeckNext(
    private val label: String,
    player: TargetPlayer,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val lookUp: suspend (PlayableItem, Boolean) -> Pair<TargetStream?, String?>,
    private val lookAgain: suspend () -> Unit,
) {
    private val maker = player as? MakesTheNextReady
    private var early: EarlyLookUp? = null

    fun isDue(leftMs: Long?): Boolean = maker != null && leftMs != null && leftMs in 0..LEAD_MS

    suspend fun follows(next: Following?) {
        val maker = maker ?: return
        val item = next?.item?.takeUnless { it.isStill || it.item.contentKind == MediaContentKind.LIVE }
        if (next == null || item == null) return forget("nothing follows by itself")
        val found = latestOf(item.item.id.value, next.picture)
        if (found == null) {
            forget("${item.item.id.value} follows now")
            begin(item, next.picture)
            return
        }
        if (!found.result.isCompleted) return
        val stream = found.result.await().getOrNull()?.first ?: return
        maker.makeReady(next.requestFor(stream))
    }

    private fun begin(item: PlayableItem, picture: Boolean) {
        Diag.log("targets", "dewidebug $label: ${item.item.id.value} follows, so it is looked up and made ready")
        val result = scope.async { runCatching { lookUp(item, picture) } }
        val mine = EarlyLookUp(item.item.id.value, picture, clock(), result)
        early = mine
        scope.launch {
            val found = result.await()
            mine.failed = found.getOrNull()?.first == null
            if (mine.failed) Diag.warn("targets", "dewidebug $label: ${mine.itemId} is asked for again when it is due")
            lookAgain()
        }
    }

    /** What was found of this one. Early trouble is no reason to fail it: then it is asked for once more. */
    fun takeLookUpOf(itemId: String, picture: Boolean): EarlyLookUp? {
        val found = latestOf(itemId, picture) ?: return null
        early = null
        return found.takeUnless { it.failed }
    }

    private fun latestOf(itemId: String, picture: Boolean): EarlyLookUp? = early?.takeIf {
        it.itemId == itemId && it.picture == picture && clock() - it.beganAtMs < GOOD_FOR_MS
    }

    fun forget(why: String) {
        val was = early ?: return
        early = null
        was.result.cancel()
        maker?.forgetWhatIsReady("$label: $why")
    }

    companion object {
        /** The phone's own is `GaplessArmer.LEAD_MS`. */
        const val LEAD_MS = 75_000L

        /** An address is good for some time only. */
        private const val GOOD_FOR_MS = 600_000L
    }
}
