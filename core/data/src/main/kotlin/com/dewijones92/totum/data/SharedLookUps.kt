package com.dewijones92.totum.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import java.util.concurrent.ConcurrentHashMap

/** Whoever asks for [K] while it is looked up joins that look-up, which goes on when they stop waiting. */
internal class SharedLookUps<K : Any, T> {
    private val running = ConcurrentHashMap<K, Deferred<T>>()

    fun of(key: K, scope: CoroutineScope, lookUp: suspend () -> T): Deferred<T> {
        // Started once it is in the map, for one that ends at once would change the map in the middle of an insert.
        val shared = running.computeIfAbsent(key) { scope.async(start = CoroutineStart.LAZY) { lookUp() } }
        shared.invokeOnCompletion { running.remove(key, shared) }
        shared.start()
        return shared
    }
}
