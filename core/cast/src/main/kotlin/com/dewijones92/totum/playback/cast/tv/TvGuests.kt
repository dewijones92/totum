package com.dewijones92.totum.playback.cast.tv

import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

public class TvGuests {
    private class Guest(val screenId: String, val key: String)

    private val everHere: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile private var guest: Guest? = null

    public val here: String? get() = guest?.screenId

    public fun screenFor(key: String): String? =
        guest?.takeIf { MessageDigest.isEqual(it.key.toByteArray(), key.toByteArray()) }?.screenId

    public fun isTv(screenId: String): Boolean = screenId in everHere

    internal fun expect(screenId: String, key: String) {
        everHere += screenId
        guest = Guest(screenId, key)
    }

    @Synchronized
    internal fun sendAway(key: String?) {
        if (guest?.key == key) guest = null
    }
}
