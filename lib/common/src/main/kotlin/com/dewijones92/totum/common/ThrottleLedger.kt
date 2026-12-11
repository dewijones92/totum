package com.dewijones92.totum.common

public class ThrottleLedger(private val now: () -> Long = System::currentTimeMillis) {

    public data class Throttle(
        val seq: Long,
        val key: String,
        val client: String,
        val bytesPerSecond: Long,
        val atMs: Long,
    )

    private val lock = Any()
    private val recent = ArrayDeque<Throttle>()
    private val counted = LinkedHashSet<String>()
    private var lastSeq = 0L

    public fun report(url: String, bytesPerSecond: Long): Throttle {
        val key = keyOf(url)
        val client = clientOf(url)
        val (throttle, first) = synchronized(lock) {
            val entry = Throttle(++lastSeq, key, client, bytesPerSecond, now())
            recent.addLast(entry)
            while (recent.size > KEEP) recent.removeFirst()
            val isFirst = counted.add(key)
            while (counted.size > KEEP_KEYS) counted.remove(counted.first())
            entry to isFirst
        }
        if (first) {
            Vitals.add("playback.throttledStreams")
            Vitals.add("playback.throttledStreams.$client")
            Diag.warn(
                "throttle",
                "dewidebug a stream from client c=$client is being served at ~${bytesPerSecond / BYTES_PER_KB}KB/s " +
                    "after its range was re-asked for twice: the server is holding it back [key=$key]",
            )
        }
        return throttle
    }

    public fun since(afterSeq: Long): List<Throttle> = synchronized(lock) { recent.filter { it.seq > afterSeq } }

    public fun blamedWithin(windowMs: Long = RECENT_MS): Boolean = synchronized(lock) {
        recent.lastOrNull()?.let { now() - it.atMs <= windowMs } ?: false
    }

    public fun clear() {
        synchronized(lock) {
            recent.clear()
            counted.clear()
        }
    }

    public companion object {
        public const val RECENT_MS: Long = 120_000L
        private const val KEEP = 32
        private const val KEEP_KEYS = 64
        private const val BYTES_PER_KB = 1024L
        private const val UNKNOWN_CLIENT = "unknown"

        public val shared: ThrottleLedger = ThrottleLedger()

        public fun keyOf(url: String): String =
            "${param(url, "id") ?: "?"}|${param(url, "expire") ?: "?"}|${clientOf(url)}"

        public fun clientOf(url: String): String = param(url, "c") ?: UNKNOWN_CLIENT

        private fun param(url: String, name: String): String? =
            Regex("[?&]$name=([^&]*)").find(url)?.groupValues?.get(1)?.takeIf { it.isNotEmpty() }
    }
}
