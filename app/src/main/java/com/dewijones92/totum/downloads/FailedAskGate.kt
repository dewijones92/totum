package com.dewijones92.totum.downloads

import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.isPermanent
import java.util.concurrent.ConcurrentHashMap

internal data class FailedAskSkip(val label: String, val say: String)

internal class FailedAskGate(private val reasonChars: Int = REASON_CHARS) {
    private val askedAgainThisSession: MutableSet<MediaItemId> = ConcurrentHashMap.newKeySet()

    fun skipFor(id: MediaItemId, state: DownloadState.Failed): FailedAskSkip? = when {
        state.isPermanent -> FailedAskSkip(
            "failed for good",
            "asking again cannot help — ${state.reason.take(reasonChars)}",
        )
        !askedAgainThisSession.add(id) -> FailedAskSkip(
            "gave up for this session",
            "the download manager gave up on it, and asking again this session did not help either",
        )
        else -> null
    }

    private companion object {
        const val REASON_CHARS = 120
    }
}
