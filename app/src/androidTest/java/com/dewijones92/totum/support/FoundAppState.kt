package com.dewijones92.totum.support

import android.content.Context
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.data.history.HistoryEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.diagnostics.DiagnosticsStore
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.playback.Chosen
import com.dewijones92.totum.settings.AppPreferences.Settings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

@Suppress("LongParameterList")
internal class FoundAppState private constructor(
    private val app: AppContainer,
    private val context: Context,
    private val queue: QueueSnapshot,
    private val settings: Settings,
    private val choices: FoundPlaybackChoices,
    private val history: List<HistoryEntry>,
    private val progress: Map<MediaItemId, PlayState>,
    private val downloads: FoundDownloads,
    private val stats: FoundStats,
    private val reports: Set<File>,
) {

    fun putBack(): List<String> {
        Thread.sleep(SETTLE_MS)
        val problems = listOfNotNull(
            attempt("queue", ::putTheQueueBack),
            attempt("downloads") { downloads.putBack(app) },
            attempt("progress", ::putTheProgressBack),
            attempt("history", ::putTheHistoryBack),
            attempt("saved playback choices") { choices.putBack(app, context) },
            attempt("settings", ::putTheSettingsBack),
            attempt("stats files") { stats.putBack(app) },
            attempt("pending reports", ::putThePendingReportsBack),
        )
        Log.i(TAG, "dewidebug the app is put back as found: ${problems.size} problem(s) $problems")
        return problems
    }

    private fun putTheQueueBack(): String? {
        val queueNow = app.playbackQueue
        if (queueNow.state.value.shape() == queue.shape()) return null
        var applied = 0
        val settled = waitUntil {
            val now = queueNow.state.value
            if (now.shape() == queue.shape()) return@waitUntil savedQueueIsTheFoundOne()
            if (applied > 0) {
                Log.i(
                    TAG,
                    "dewidebug the queue changed again after put-back #$applied, so it is re-applied: " +
                        "now ${now.described()}, found ${queue.described()}",
                )
            }
            applied++
            queueNow.reorder("a test is over: the queue is put back as found (put-back #$applied)") { queue }
            false
        }
        Log.i(TAG, "dewidebug queue put-back over: settled=$settled after $applied put-back(s)")
        return if (settled) {
            null
        } else {
            "the queue of ${queue.entries.size} item(s) was not put back and saved within ${PUT_BACK_MS}ms " +
                "($applied put-back(s); now ${queueNow.state.value.described()}; " +
                "saved matches=${savedQueueIsTheFoundOne()})"
        }
    }

    private fun QueueSnapshot.described() =
        "${entries.size} item(s) cursor=$currentIndex [${entries.take(SHOWN).joinToString { it.item.item.id.value }}]"

    private fun savedQueueIsTheFoundOne() =
        runBlocking { app.queueStore.load() }.entryIdsAndCursor() == queue.entryIdsAndCursor()

    private fun QueueSnapshot.shape() =
        listOf(entries.map { it.item.item.id to it.group }, currentIndex, anchor, nextStack)

    private fun QueueSnapshot.entryIdsAndCursor() = entries.map { it.item.item.id } to currentIndex

    private fun putTheProgressBack(): String? = runBlocking {
        val now = app.playbackProgressStore.observeStates().first()
        val changed = (now.keys + progress.keys).filter {
            (progress[it] ?: PlayState.Unplayed) != (now[it] ?: PlayState.Unplayed)
        }
        changed.forEach { id -> putProgressBack(id, progress[id] ?: PlayState.Unplayed) }
        Log.i(TAG, "dewidebug progress put back for ${changed.size} item(s)")
        null
    }

    private suspend fun putProgressBack(id: MediaItemId, found: PlayState) = when (found) {
        PlayState.Unplayed -> app.playbackProgressStore.setPlayed(id, played = false)
        PlayState.Played -> app.playbackProgressStore.setPlayed(id, played = true)
        is PlayState.InProgress ->
            app.playbackProgressStore.save(id, found.positionMs, found.durationMs, Chosen.AS_A_RECORD)
    }

    private fun putTheHistoryBack(): String? = runBlocking {
        if (historyOf(app).identities() == history.identities()) return@runBlocking null
        app.playHistoryStore.clear()
        app.playHistoryStore.restore(history)
        "the play history was not put back".takeUnless { historyOf(app).identities() == history.identities() }
    }

    private fun List<HistoryEntry>.identities() = map { it.played.item.id to it.on }

    private fun putTheSettingsBack(): String? {
        val put = app.appPreferences.putBack(settings)
        Log.i(TAG, "dewidebug settings put back: $put")
        val now = app.appPreferences.settings.value
        return "settings still differ from what was found: $now was $settings".takeUnless { now == settings }
    }

    private fun putThePendingReportsBack(): String? {
        val added = DiagnosticsStore.pending(context).filterNot { it in reports }
        added.forEach { it.delete() }
        Log.i(TAG, "dewidebug ${added.size} pending report(s) written by the test were deleted")
        return null
    }

    @Suppress("TooGenericExceptionCaught")
    private fun attempt(what: String, put: () -> String?): String? = try {
        put()?.let { "$what: $it" }
    } catch (failure: Exception) {
        "$what: could not be put back (${failure::class.simpleName}: ${failure.message})"
    }

    companion object {
        private const val TAG = "LeavesTheAppAsItFound"
        private const val SETTLE_MS = 1_500L
        private const val HYDRATE_MS = 30_000L
        private const val PUT_BACK_MS = 10_000L
        private const val POLL_MS = 100L
        private const val SHOWN = 5

        fun take(): FoundAppState {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val app = (context.applicationContext as TotumApplication).container
            // What the test before this one was told would lie over the bottom of this one's page.
            app.teller.forget()
            val loaded = runBlocking { withTimeoutOrNull(HYDRATE_MS) { app.playbackQueue.hydrated.first { it } } }
            check(loaded == true) {
                "the saved queue never loaded, so it cannot be promised back after the test: the test is not run"
            }
            val stats = FoundStats.take(context, app)
            val found = FoundAppState(
                app = app,
                context = context,
                queue = app.playbackQueue.state.value,
                settings = app.appPreferences.settings.value,
                choices = FoundPlaybackChoices.take(context),
                history = historyOf(app),
                progress = runBlocking { app.playbackProgressStore.observeStates().first() },
                downloads = FoundDownloads.take(app),
                stats = stats,
                reports = DiagnosticsStore.pending(context).toSet(),
            )
            Log.i(
                TAG,
                "dewidebug found: queue=${found.queue.entries.size} item(s) cursor=${found.queue.currentIndex} " +
                    "history=${found.history.size} progress=${found.progress.size} reports=${found.reports.size} " +
                    "choices=${found.choices}",
            )
            return found
        }

        private fun historyOf(app: AppContainer): List<HistoryEntry> = runBlocking {
            val items = app.playHistoryStore.observe().first()
            val on = app.playHistoryStore.observePlayedOn().first()
            items.map { HistoryEntry(it, on[it.item.id.value]) }
        }

        private fun waitUntil(done: () -> Boolean): Boolean {
            val deadline = System.currentTimeMillis() + PUT_BACK_MS
            while (!done()) {
                if (System.currentTimeMillis() > deadline) return false
                Thread.sleep(POLL_MS)
            }
            return true
        }
    }
}
