package com.dewijones92.totum.data.download

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

internal class FetchPermit(val mayFetch: () -> Boolean) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<FetchPermit>
}

internal suspend fun currentFetchPermit(): () -> Boolean = coroutineContext[FetchPermit]?.mayFetch ?: { true }
