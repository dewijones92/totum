package com.dewijones92.totum.playback

internal class StreamOwners(private val kept: Int = KEPT) {

    private val owners = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > kept
    }

    fun handed(itemId: String, url: String?): String? {
        val key = url?.let { youTubeKey(it) } ?: return null
        if (itemId.isBlank()) return null
        return synchronized(owners) { owners.put(key, itemId) }?.takeIf { it != itemId }
    }

    fun ownerOf(key: String): String? = synchronized(owners) { owners[key] }

    companion object {
        private const val KEPT = 128

        fun youTubeKey(url: String): String? = PlaybackCacheKeys.key(url)?.takeIf { it.startsWith("yt:") }
    }
}
