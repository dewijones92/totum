package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.ReconciledAccountProgress
import com.dewijones92.totum.domain.accountGranularityMs
import com.dewijones92.totum.innertube.feeds.AccountProgress
import java.util.concurrent.ConcurrentHashMap

internal class AccountResets(
    private val reconciled: ReconciledAccountProgress,
    private val resetsToSend: suspend () -> Set<MediaItemId>,
    private val now: () -> Long,
) {
    private class Reset(val atMs: Long, val reachedMs: Long)

    private val recent = ConcurrentHashMap<MediaItemId, Reset>()

    fun note(itemId: MediaItemId, before: PlayState) {
        val nowMs = now()
        recent.values.removeIf { nowMs - it.atMs > SETTLES_WITHIN_MS }
        when (before) {
            PlayState.Unplayed -> Unit
            PlayState.Played -> recent[itemId] = Reset(nowMs, reachedMs = Long.MAX_VALUE)
            is PlayState.InProgress -> recent[itemId] = Reset(nowMs, before.positionMs)
        }
    }

    fun forget() = recent.clear()

    suspend fun settleAll(account: Map<String, AccountProgress>) {
        val marked = recent.keys.toSet() + resetsToSend()
        marked.forEach { itemId -> account[itemId.value]?.let { settle(itemId, it) } }
    }

    suspend fun settle(itemId: MediaItemId, remote: AccountProgress) {
        val alreadyUsedMs = reconciled.reconciledMs(itemId)
        if (remote.positionMs == alreadyUsedMs || !isFromBefore(itemId, remote)) return
        reconciled.reconcile(itemId, remote.positionMs)
        Diag.log(
            "yt-sync",
            "dewidebug the account's ${remote.positionMs}ms for ${itemId.value} is from before it was marked " +
                "unplayed, so it is now acted on and cannot bring the old place back " +
                "[reachedHere=${recent[itemId]?.reachedMs ?: "unknown"} alreadyUsed=${alreadyUsedMs ?: "none"}]",
        )
    }

    private suspend fun isFromBefore(itemId: MediaItemId, remote: AccountProgress): Boolean {
        val reset = recent[itemId]?.takeIf { now() - it.atMs <= SETTLES_WITHIN_MS }
        val isOurOwnEcho = reset != null &&
            remote.positionMs - accountGranularityMs(remote.durationMs) <= reset.reachedMs
        return isOurOwnEcho || itemId in resetsToSend()
    }

    companion object {
        const val SETTLES_WITHIN_MS = 10L * 60 * 1000
    }
}
