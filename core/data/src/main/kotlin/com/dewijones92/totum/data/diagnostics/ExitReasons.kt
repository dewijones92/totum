package com.dewijones92.totum.data.diagnostics

import com.dewijones92.totum.common.ReportRedactor
import java.io.InputStream

public data class ProcessExit(
    val reason: Int,
    val description: String?,
    val status: Int,
    val importance: Int,
    val pssKb: Long,
    val rssKb: Long,
    val timestampMs: Long,
    val processName: String,
    val pid: Int,
)

public enum class ExitHandling(public val words: String, public val short: String) {
    REPORT("unexpected, so it is sent as an exit report", "reported"),
    ALREADY_REPORTED(
        "a Java crash, which our own crash handler reports, so it is not reported a second time",
        "already reported by the crash handler",
    ),
    LOG_ONLY("expected, so it is logged and not reported", "logged only"),
}

public object ExitReasons {

    private class Reason(val words: String, val handling: ExitHandling)

    private val REASONS: Map<Int, Reason> = mapOf(
        0 to Reason("an unknown reason (Android did not say)", ExitHandling.REPORT),
        1 to Reason("the app ended its own process", ExitHandling.LOG_ONLY),
        2 to Reason("killed by a signal", ExitHandling.REPORT),
        3 to Reason("killed by Android's low-memory killer", ExitHandling.REPORT),
        4 to Reason("a Java crash (an uncaught exception)", ExitHandling.ALREADY_REPORTED),
        5 to Reason("a native crash", ExitHandling.REPORT),
        6 to Reason("the app was not responding (an ANR)", ExitHandling.REPORT),
        7 to Reason("it failed while starting up", ExitHandling.REPORT),
        8 to Reason("a permission was changed", ExitHandling.LOG_ONLY),
        9 to Reason("killed for using too much of a resource (excessive resource use)", ExitHandling.REPORT),
        10 to Reason(
            "the person stopped it (swiped it away from Recents, force stop, clear data or the like)",
            ExitHandling.LOG_ONLY,
        ),
        11 to Reason("the person's user was stopped", ExitHandling.LOG_ONLY),
        12 to Reason("a process it depended on died", ExitHandling.REPORT),
        13 to Reason("killed by Android for another reason it gives no code for", ExitHandling.REPORT),
        14 to Reason("killed by Android's freezer while frozen", ExitHandling.REPORT),
        15 to Reason("its package was changed (enabled, disabled or the like)", ExitHandling.LOG_ONLY),
        16 to Reason("the app was updated", ExitHandling.LOG_ONLY),
    )

    private const val OTHER = 13
    private const val LOW_MEMORY = 3
    private const val FREEZER = 14
    private const val JAVA_CRASH = 4
    private val REPORTED_ONLY_WHEN_NOTICEABLE = setOf(LOW_MEMORY, OTHER, FREEZER)
    private const val SIGNALED = 2
    private const val EXIT_SELF = 1

    private const val PERCEPTIBLE = 230
    private const val MS_PER_MINUTE = 60_000L

    private val IMPORTANCE: Map<Int, String> = mapOf(
        100 to "on screen (foreground)",
        125 to "a foreground service",
        200 to "visible",
        230 to "perceptible (for example playing sound)",
        300 to "a background service",
        325 to "on top while the screen was off",
        350 to "heavy-weight, could not save its state",
        400 to "cached in the background",
        1000 to "gone",
    )

    public fun words(reason: Int): String =
        REASONS[reason]?.words ?: "a reason this build does not know (Android's code $reason)"

    public fun importanceWords(importance: Int): String = IMPORTANCE[importance] ?: "importance $importance"

    public fun handlingOf(exit: ProcessExit, javaCrashReported: Boolean = true): ExitHandling = when {
        unnoticed(exit) -> ExitHandling.LOG_ONLY
        exit.reason == JAVA_CRASH && !javaCrashReported -> ExitHandling.REPORT
        else -> REASONS[exit.reason]?.handling ?: ExitHandling.REPORT
    }

    public fun whyHandled(exit: ProcessExit, javaCrashReported: Boolean = true): String = when {
        unnoticed(exit) ->
            "expected: Android ended a process the person could not notice " +
                "(${importanceWords(exit.importance)}), so it is logged and not reported"
        exit.reason == JAVA_CRASH && !javaCrashReported ->
            "a Java crash our own crash handler wrote no report for (none noted for pid ${exit.pid} in the " +
                "${ReportedCrashes.DEATH_WITHIN_MS / MS_PER_MINUTE} minutes before it ended), " +
                "so it is sent as an exit report"
        else -> handlingOf(exit, javaCrashReported).words
    }

    private fun unnoticed(exit: ProcessExit): Boolean =
        exit.reason in REPORTED_ONLY_WHEN_NOTICEABLE && exit.importance > PERCEPTIBLE

    public fun statusWords(exit: ProcessExit): String = when (exit.reason) {
        SIGNALED -> "signal ${exit.status}"
        EXIT_SELF -> "exit code ${exit.status}"
        else -> "status ${exit.status} (Android gives it a meaning only for an own exit or a signal)"
    }
}

public object ExitTraces {
    public const val MAX_BYTES: Int = 256 * 1024
    public const val MAX_CHARS: Int = 20_000
    private const val TEXT_SHARE_PERCENT = 95L
    private const val PERCENT = 100L
    private const val PRINTABLE_FIRST = 32
    private const val PRINTABLE_LAST = 126
    private const val HIGH_BYTE = 128
    private const val BYTE_MASK = 0xff
    private const val TAB = 9
    private const val LINE_FEED = 10
    private const val CARRIAGE_RETURN = 13

    public fun readBounded(stream: InputStream, limit: Int = MAX_BYTES): ByteArray =
        stream.use { it.readNBytes(limit + 1) }

    private val REDACTOR = ReportRedactor()

    private const val NATIVE_CRASH = 5

    private const val WHAT_THE_REPORT_SAYS =
        "the reason, Android's description, the status and the importance above are what this report says"

    public val NATIVE_CRASH_TRACE: String =
        "not included: a native crash's trace is its tombstone, which carries raw memory and registers that could " +
            "hold a secret, so it is never read; $WHAT_THE_REPORT_SAYS"

    public fun neverRead(exit: ProcessExit): Boolean = exit.reason == NATIVE_CRASH

    public fun excerpt(
        bytes: ByteArray?,
        limit: Int = MAX_BYTES,
        maxChars: Int = MAX_CHARS,
        redact: (String) -> String = REDACTOR::redact,
    ): String {
        if (bytes == null || bytes.isEmpty()) return "Android kept no trace for this end"
        val read = bytes.copyOf(minOf(bytes.size, limit))
        val longer = if (bytes.size > limit) " (the trace was longer; only its first $limit bytes were read)" else ""
        if (!looksLikeText(read)) {
            return "a binary trace of ${read.size} bytes (a native crash's tombstone, in protobuf form): not " +
                "included, because a tombstone carries raw memory and registers that could hold a secret; " +
                WHAT_THE_REPORT_SAYS
        }
        val text = redact(String(read, Charsets.UTF_8))
        val cut = if (text.length > maxChars) {
            text.take(maxChars) + "\n… cut at $maxChars of ${text.length} characters"
        } else {
            text
        }
        return cut + longer
    }

    private fun looksLikeText(bytes: ByteArray): Boolean {
        val printable = bytes.count { byte ->
            val c = byte.toInt() and BYTE_MASK
            c == TAB || c == LINE_FEED || c == CARRIAGE_RETURN || c in PRINTABLE_FIRST..PRINTABLE_LAST || c >= HIGH_BYTE
        }
        return printable * PERCENT >= bytes.size * TEXT_SHARE_PERCENT
    }
}
