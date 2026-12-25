package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

public data class FailedUpgrade(
    public val failure: DownloadState.Failed,
    public val soundOnly: Boolean,
    public val askedAtEpochMs: Long,
)

internal class FailedUpgrades(private val changed: () -> Unit) {
    private val held = MutableStateFlow<Map<MediaItemId, FailedUpgrade>>(emptyMap())

    val now: StateFlow<Map<MediaItemId, FailedUpgrade>> = held.asStateFlow()

    fun put(id: MediaItemId, failed: FailedUpgrade) {
        held.update { it + (id to failed) }
        changed()
    }

    fun remove(id: MediaItemId) {
        if (id !in held.value) return
        held.update { it - id }
        changed()
    }

    fun read(parts: List<String>) {
        if (parts.size != PARTS) return
        val asked = parts[ASKED_AT].toLongOrNull() ?: return
        val failed = FailedUpgrade(DownloadState.Failed(parts.last()), soundOnly = parts[SOUND_AT] == SOUND, asked)
        held.update { it + (MediaItemId(parts[ID_AT]) to failed) }
    }

    fun lines(): String = held.value.entries.joinToString("") { (id, failed) ->
        val reason = failed.failure.reason.replace(BREAKS, " ")
        "$MARK\t${id.value}\t${if (failed.soundOnly) SOUND else PICTURE}\t${failed.askedAtEpochMs}\t$reason\n"
    }

    companion object {
        const val MARK = "failedupgrade"
        private const val PARTS = 5
        private const val ID_AT = 1
        private const val SOUND_AT = 2
        private const val ASKED_AT = 3
        private const val SOUND = "1"
        private const val PICTURE = "0"
        private val BREAKS = Regex("[\\t\\r\\n]+")
    }
}
