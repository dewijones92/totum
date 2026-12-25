package com.dewijones92.totum.data.download

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

internal enum class FetchRight { ALLOWED, NO_SIGNAL, NOT_THIS_NETWORK }

internal class FetchPermit(val now: () -> FetchRight) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<FetchPermit>
}

internal suspend fun currentFetchRight(): () -> FetchRight =
    coroutineContext[FetchPermit]?.now ?: { FetchRight.ALLOWED }

internal suspend fun currentFetchPermit(): () -> Boolean {
    val right = currentFetchRight()
    return { right() == FetchRight.ALLOWED }
}

internal const val WAITS_FOR_ITS_NETWORK = "it waits for a connection this download may use"
