package com.dewijones92.totum.diagnostics

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * A report has to answer the questions we send it to answer.
 *
 * This exists because 0.1.346 did not. It carried the whole 97-item queue, every setting and a full
 * logcat, and **not one word about what was on the disk** — so "was the item downloaded?", the first
 * question of an offline-playback report, could not be answered from it at all and the diagnosis had
 * to come from reading code instead (2026-08-06).
 *
 * Asserting the KEYS rather than their values, because the values depend on the device and the keys
 * are the contract: whoever removes one has to see this fail and decide deliberately. Dewi's rule —
 * verbose logs and diagnostics are a MUST, and must be readable after the fact.
 */
class DiagnosticsContentTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as TotumApplication
    private val container get() = app.container

    private val queued = PlayableItem(
        MediaItem(
            id = MediaItemId("diagnostics-probe"),
            sourceId = SourceId("test"),
            title = "an item to report on",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.test/probe.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    @Before
    fun queueSomethingToReportOn() {
        runBlocking(Dispatchers.Main) { container.playbackQueue.enqueue(queued, local = true) }
    }

    /**
     * A logcat tail bigger than a pipe still reaches the report.
     *
     * The crash path bounds `logcat -d -t 1500` so a wedged `logd` cannot hang a dying process.
     * Bounding it with `waitFor` BEFORE draining the pipe deadlocks instead: the child blocks on
     * a full 64KiB pipe, never exits, the wait always times out, and `destroyForcibly` then
     * closes the stream so the read throws — losing the whole logcat, silently, on exactly the
     * reports that matter most. The bound has to be on the DRAIN.
     *
     * The size has to be MANUFACTURED, which is the point of the loop below: an app can only read
     * its **own** logcat, so an idle test run has about 20KB of it — comfortably under a pipe, so
     * the deadlock does not show. It shows after a long session of the generous logging this
     * project mandates, which is precisely when a crash report is worth having.
     */
    @Test
    fun aLogcatTailBiggerThanAPipeStillReachesTheReport() {
        // Enough of the app's own log to overflow a 64KiB pipe, within the 1500-line tail.
        // In portions, for Gradle reads this log over adb too, and all at once it may cost adb the emulator (ADR 273).
        (0 until LOUD_LINES).chunked(LINES_AT_ONCE).forEach { portion ->
            portion.forEach { Log.i("dewidebug", "pipe-filler $it ${"x".repeat(LINE_PADDING)}") }
            Thread.sleep(BETWEEN_PORTIONS_MS)
        }
        val before = DiagnosticsStore.pending(context).toSet()

        container.sendDiagnostics("logcat size probe")

        val written = DiagnosticsStore.pending(context).firstOrNull { it !in before }
        assertTrue("no report was written", written != null)
        val logcat = JSONObject(written!!.readText()).getString("logcat")
        assertTrue(
            "logcat was ${logcat.length} chars — a pipe holds 65536, so this is one bufferful " +
                "and the drain is being cut short rather than bounded",
            logcat.length > ONE_PIPEFUL,
        )
    }

    @Test
    fun `a diagnostics report says what is on the disk and how the heap looks`() {
        val before = DiagnosticsStore.pending(context).toSet()
        container.sendDiagnostics("written by DiagnosticsContentTest")

        val written = DiagnosticsStore.pending(context).firstOrNull { it !in before }
        assertTrue("no report was written at all", written != null)
        val report = JSONObject(written!!.readText())
        val state = report.optJSONObject("state")
        assertTrue("the report carries no state block", state != null)

        REQUIRED_STATE_KEYS.forEach { key ->
            assertTrue(
                "a report without \"$key\" cannot answer the question it exists for. " +
                    "Present: ${state!!.keys().asSequence().sorted().toList()}",
                state.has(key),
            )
        }
        REQUIRED_TOP_LEVEL.forEach { key ->
            assertTrue("the report is missing \"$key\"", report.has(key))
        }
        assertEquals(
            "the report must count the reports already waiting on the phone",
            before.size,
            report.getInt("pendingReports"),
        )
        // The per-item line specifically, since a count cannot say whether the item that was TAPPED
        // was on the disk — which is exactly what 0.1.346 could not tell us.
        assertTrue(
            "the queue's per-item download states must name the item",
            state!!.getString("downloads.queueStates").contains("an item to report on"),
        )
    }

    /**
     * The note reaches the report, which is the whole point of asking for one.
     *
     * Dewi, 2026-08-15: he wanted a box to type what went wrong into, because a report is four
     * hundred events and the sentence "[wharffronts] video not playing, skipping to another [Rest Is
     * Potatoes] video" is what made 0.1.383 diagnosable. A box that types into nothing would be
     * indistinguishable from one that works, right up until the report that needed it.
     */
    @Test
    fun `what the user typed reaches the report`() {
        val typed = "tapped the WharfFronts video and it jumped to another one"
        val before = DiagnosticsStore.pending(context).toSet()

        container.sendDiagnostics(diagnosticsNote(typed, "Sent by hand from Settings"))

        val written = DiagnosticsStore.pending(context).firstOrNull { it !in before }
        assertTrue("no report was written at all", written != null)
        assertEquals(typed, JSONObject(written!!.readText()).optString("note"))
    }

    private companion object {
        /** A Linux pipe holds 64KiB; at or below that, a deadlocked drain looks like a working one. */
        const val ONE_PIPEFUL = 65_536

        /** Within `logcat -t 1500`, and together comfortably over a pipe. */
        const val LOUD_LINES = 900
        const val LINES_AT_ONCE = 50
        const val BETWEEN_PORTIONS_MS = 20L
        const val LINE_PADDING = 120

        val REQUIRED_STATE_KEYS = listOf(
            "playing.title",
            "playing.positionMs",
            "playing.route",
            "queue.size",
            "queue.items",
            "downloads.queueReady",
            "downloads.queueWaiting",
            "downloads.queueUnavailableOffline",
            "downloads.queueNotAutomatic",
            "downloads.cancelledByYou",
            "downloads.onDisk",
            "downloads.queueStates",
            "settings.playbackMode",
            "settings.autoDownloadQueue",
            "settings.sabrPlayback",
            "settings.skipCategories",
            "settings.homeServer",
            "yt-sync.outbound",
            "yt-sync.pendingUpdates",
            "network.metered",
            "firstUses",
        )

        /** The heap as numbers, not prose: "was it near the ceiling?" must be comparable. */
        val REQUIRED_TOP_LEVEL = listOf(
            "heapUsedMb",
            "heapMaxMb",
            "nativeHeapMb",
            "appVersion",
            "gitCommit",
            "pendingReports",
            "pendingReportsKb",
        )
    }
}
