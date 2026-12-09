package com.dewijones92.totum.data.download

import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

public class DownloadOriginMark(public val origin: DownloadOrigin) : AbstractCoroutineContextElement(Key) {
    public companion object Key : CoroutineContext.Key<DownloadOriginMark>

    override fun toString(): String = "DownloadOriginMark($origin)"
}

public suspend fun <T> withDownloadOrigin(origin: DownloadOrigin, block: suspend () -> T): T =
    withContext(DownloadOriginMark(origin)) { block() }

public suspend fun currentDownloadOrigin(): DownloadOrigin =
    coroutineContext[DownloadOriginMark]?.origin ?: DownloadOrigin.HAND
