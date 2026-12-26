package com.dewijones92.totum.common

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * A rolling in-memory trail of what the app just did, sent with a crash so the failure
 * arrives with the story that led to it.
 *
 * It lives here — in the platform-neutral module every other module already depends on —
 * rather than in `:app`, because the most valuable breadcrumbs come from the lower
 * layers: playback transitions, codec rejections, extraction failures. A trail that only
 * the UI could write would miss exactly the lines that diagnose a bug.
 *
 * Bounded by **time first, count second**: "what was the app doing when it went wrong" is
 * a question about the last half hour, not the last N events, and a chatty minute of
 * position ticks must not push out the thing that actually broke twenty minutes ago.
 */
public object Breadcrumbs {

    /**
     * Nothing younger than this is ever dropped. Chosen to match how a problem is
     * actually reported — noticed now, sent a few minutes later, after the interesting
     * part has already scrolled past.
     */
    private const val RETENTION_MS = 30 * 60 * 1_000L

    /**
     * Kept regardless of age, so a quiet session still has context. Well above the "last
     * 30 events" originally asked for: 30 can be a single second of position ticks.
     */
    private const val MIN_ENTRIES = 400

    /** A ceiling on memory, for a session chatty enough that 30 minutes is a lot of lines. */
    private const val MAX_ENTRIES = 5_000

    private const val KEPT_RETENTION_MS = 12 * 60 * 60 * 1_000L

    public const val KEPT_MAX_ENTRIES: Int = 1_000

    public const val RING_TAG: String = "log-ring"

    public val KEPT_TAGS: Set<String> =
        setOf(
            "Exsurge", "DailyAlarm", "reminders", "cast", "home", "ask", "speakers", "morning", "spoiler", "targets",
            "jobs", "ai-job", "jellyfin", "trip", "kidlock", "uploads", "queue", "group", "yt-sync-item",
            "radio", "discover", "download", "fullscreen", "codec", "advance", "first-use", "exits",
            "tee", "tv-receiver",
        )

    private val entries = ConcurrentLinkedDeque<Entry>()
    private val count = AtomicInteger()
    private val kept = KeptRing(KEPT_MAX_ENTRIES, KEPT_RETENTION_MS)
    private val sequence = AtomicLong()

    public data class Entry(val atEpochMs: Long, val tag: String, val message: String, val seq: Long = 0)

    public fun record(tag: String, message: String) {
        val now = System.currentTimeMillis()
        val entry = Entry(now, tag, message, sequence.incrementAndGet())
        if (tag in KEPT_TAGS) {
            kept.add(entry, now)
        } else {
            entries.addLast(entry)
            count.incrementAndGet()
            trim(now)
        }
    }

    private fun ringLine(all: List<Entry>): Entry? {
        val dropped = kept.squeezedByTag().filterValues { it > 0 }
        if (dropped.isEmpty()) return null
        val total = dropped.values.sum()
        val byTag = dropped.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key}=${it.value}" }
        return Entry(
            atEpochMs = all.minOfOrNull { it.atEpochMs } ?: System.currentTimeMillis(),
            tag = RING_TAG,
            message = "kept log ring: $total line(s) were dropped since the app started because a tag was over its " +
                "share of the $KEPT_MAX_ENTRIES kept lines, by tag: $byTag",
            seq = Long.MIN_VALUE,
        )
    }

    /**
     * Drops an entry only when it is **both** beyond the count floor and older than the
     * retention window — so age protects a line the count would have evicted, and the
     * count protects a line that age would have.
     */
    private fun trim(now: Long) {
        while (count.get() > MAX_ENTRIES) dropOldest()
        while (count.get() > MIN_ENTRIES) {
            val oldest = entries.peekFirst() ?: return
            if (now - oldest.atEpochMs <= RETENTION_MS) return
            dropOldest()
        }
    }

    private fun dropOldest() {
        if (entries.pollFirst() != null) count.decrementAndGet() else count.set(0)
    }

    public const val BEFORE_RESTART: String = "[before restart] "

    private val restoredSequence = AtomicLong(Long.MIN_VALUE / 2)

    public fun restore(restored: List<Entry>) {
        val carried = restored.filter { it.tag != RING_TAG }.sortedBy { it.atEpochMs }.map { entry ->
            val seq = restoredSequence.incrementAndGet()
            if (entry.message.startsWith(BEFORE_RESTART)) {
                entry.copy(seq = seq)
            } else {
                entry.copy(message = BEFORE_RESTART + entry.message, seq = seq)
            }
        }
        carried.asReversed().forEach { marked ->
            if (marked.tag in KEPT_TAGS) {
                kept.addFirst(marked)
            } else {
                entries.addFirst(marked)
                count.incrementAndGet()
            }
        }
    }

    /** The newest [most] of [lines], whatever their age, with every tag given the share it has in the running log. */
    public fun shared(lines: List<Entry>, most: Int): List<Entry> {
        val ring = KeptRing(most, retentionMs = Long.MAX_VALUE)
        lines.forEach { ring.add(it, it.atEpochMs) }
        return ring.all()
    }

    /** Oldest first, so a report reads top-to-bottom as a story. */
    public fun snapshot(): List<Entry> {
        val all = entries.toList() + kept.all()
        return (all + listOfNotNull(ringLine(all))).sortedWith(compareBy({ it.atEpochMs }, { it.seq }))
    }

    public fun clear() {
        entries.clear()
        count.set(0)
        kept.clear()
    }

    public fun formatTime(epochMs: Long): String =
        TIME_FORMAT.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

    private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
}

/**
 * The one call for "log this and remember it" — used from every module in place of
 * `android.util.Log`, so anything worth logging is also crash context.
 *
 * Printing is delegated to a [Sink] the platform installs, which is what lets this
 * object live in a pure-JVM module: `:app` installs an `android.util.Log` sink at
 * startup, tests leave the silent default in place.
 */
public object Diag {

    public enum class Level { INFO, WARN }

    public fun interface Sink {
        public fun write(level: Level, tag: String, message: String, error: Throwable?)
    }

    /** Silent by default so unit tests and pure-JVM callers need no setup. */
    public var sink: Sink = Sink { _, _, _, _ -> }

    public fun interface Recorder {
        public fun save(kind: String, detail: String, trail: List<Breadcrumbs.Entry>)
    }

    public var recorder: Recorder = Recorder { _, _, _ -> }

    public fun saveTrail(kind: String, detail: String) {
        log("diagnostics", "flight recorder: saving the trail ($kind) because $detail")
        runCatching { recorder.save(kind, detail, Breadcrumbs.snapshot()) }
            .onFailure { warn("diagnostics", "flight recorder could not save the trail ($kind: $detail)", it) }
    }

    public fun log(tag: String, message: String) {
        Breadcrumbs.record(tag, message)
        sink.write(Level.INFO, tag, message, null)
    }

    /** Records a throwable that was handled, so swallowed failures still leave a trail. */
    public fun warn(tag: String, message: String, error: Throwable? = null) {
        val text = if (error == null) message else "$message — ${error.javaClass.name}: ${error.message}"
        Breadcrumbs.record(tag, text)
        sink.write(Level.WARN, tag, text, error)
    }

    /** The single logcat tag everything goes out under, so `logcat -s dewidebug` sees it all. */
    public const val LOGCAT_TAG: String = "dewidebug"
}
