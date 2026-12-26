package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.NO_SMALLER_COPY
import com.dewijones92.totum.domain.ONLY_ITS_SOUND
import com.dewijones92.totum.domain.pictureStopped
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.coroutineContext

internal data class AskedHeight(val most: Int, val firm: Boolean = false) {
    override fun toString(): String = if (firm) "$most and no more" else "$most"
}

private object FirmHeight : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<FirmHeight>
}

public suspend fun <T> withFirmHeight(block: suspend () -> T): T = withContext(FirmHeight) { block() }

internal suspend fun heightIsFirm(): Boolean = coroutineContext[FirmHeight.Key] != null

internal suspend fun askedHeight(most: Int?): AskedHeight? = most?.let { AskedHeight(it, heightIsFirm()) }

internal fun AskedHeight?.mark(): CoroutineContext =
    if (this?.firm == true) FirmHeight else EmptyCoroutineContext

internal fun DownloadState.asTheVideoAskedFor(): DownloadState =
    if (this is DownloadState.Downloaded && audioOnly) {
        pictureStoppedAt?.let(::pictureStopped) ?: DownloadState.Failed(ONLY_ITS_SOUND)
    } else {
        this
    }

internal fun DownloadState.over(held: DownloadState.Downloaded?, audioOnly: Boolean): DownloadState =
    if (audioOnly || held?.audioOnly != false) this else asTheVideoAskedFor()

internal fun DownloadState.within(asked: AskedHeight?): DownloadState {
    val found = (this as? DownloadState.Downloaded)?.height ?: return this
    if (asked == null || !asked.firm || found <= asked.most) return this
    return DownloadState.Failed("$NO_SMALLER_COPY: it came at ${found}p, and ${asked.most}p is the most asked for")
}
