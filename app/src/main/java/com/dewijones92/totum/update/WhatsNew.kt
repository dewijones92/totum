package com.dewijones92.totum.update

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.NewChange
import com.dewijones92.totum.data.update.NewSince
import com.dewijones92.totum.data.update.NewsList
import com.dewijones92.totum.data.update.NewsLookup
import com.dewijones92.totum.data.update.ReleaseLookup
import com.dewijones92.totum.data.update.ReleaseSource
import com.dewijones92.totum.data.update.WhatsNewLists
import com.dewijones92.totum.data.update.WhatsNewVerdict
import com.dewijones92.totum.data.update.changesFromNotes
import com.dewijones92.totum.data.update.newSince
import com.dewijones92.totum.data.update.whatsNewVerdict
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.ZoneId

data class WhatsNewCard(val version: String, val news: NewSince)

/** What the page shows: null [changes] until a list was read, and in [trouble] why the newest did not come. */
data class WhatsNewPage(
    val changes: List<NewChange>? = null,
    val asking: Boolean = false,
    val trouble: String? = null,
)

interface LastSeenVersion {
    var value: String?
}

class PrefsLastSeenVersion(context: Context) : LastSeenVersion {
    private val prefs = context.getSharedPreferences("whats_new", Context.MODE_PRIVATE)

    override var value: String?
        get() = prefs.getString(KEY, null)
        set(version) = prefs.edit { putString(KEY, version) }

    private companion object {
        const val KEY = "last_seen_version"
    }
}

class WhatsNew(
    private val installedName: String,
    private val source: ReleaseSource,
    private val lists: WhatsNewLists,
    private val seen: LastSeenVersion,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val freshInstall: () -> Boolean,
) {
    private val mutableCard = MutableStateFlow<WhatsNewCard?>(null)
    val card: StateFlow<WhatsNewCard?> = mutableCard.asStateFlow()

    private val mutablePage = MutableStateFlow(WhatsNewPage())
    val page: StateFlow<WhatsNewPage> = mutablePage.asStateFlow()

    @Volatile private var lastOutcome = "not run yet"

    @Volatile private var lastList = "none read yet"

    @Volatile private var newestShown = false

    suspend fun load() {
        val installed = AppVersion.parse(installedName)
        val lastSeen = seen.value
        val fresh = freshInstall()
        val verdict = whatsNewVerdict(installed, lastSeen, fresh)
        Diag.log(TAG, "load: installed=$installedName lastSeen=${lastSeen ?: "none"} freshInstall=$fresh -> $verdict")
        lastOutcome = when (verdict) {
            WhatsNewVerdict.Nothing -> "nothing to show"
            WhatsNewVerdict.RecordOnly -> record(installed, "a fresh install, so no card")
            WhatsNewVerdict.Show -> show(checkNotNull(installed), lastSeen?.let(AppVersion::parse))
        }
        Diag.log(TAG, "load: $lastOutcome")
    }

    fun dismiss() {
        val card = mutableCard.value ?: return
        Diag.log(TAG, "card for ${card.version} dismissed")
        seen.value = card.version
        mutableCard.value = null
    }

    /** Fills [page]: at once with the list kept on this phone, then with this version's own through [ask]. */
    suspend fun openPage(ask: suspend (suspend () -> NewsLookup) -> NewsLookup) {
        val installed = AppVersion.parse(installedName)
        val kept = lists.kept()?.also { publish(it, "kept on this phone") }
        Diag.log(TAG, "page opened: installed=$installedName kept=${kept?.version ?: "none"}")
        if (installed == null || kept?.version == installed) return
        mutablePage.update { it.copy(asking = true, trouble = null) }
        var trouble: String? = null
        try {
            when (val lookup = ask { lists.of(installed) }) {
                is NewsLookup.Found -> publish(lookup.list, "fetched for the page")
                is NewsLookup.Unavailable -> trouble = lookup.detail
            }
        } catch (stopped: CancellationException) {
            trouble = STOPPED
            throw stopped
        } finally {
            mutablePage.update { it.copy(asking = false, trouble = trouble.takeUnless { newestShown }) }
            trouble?.let { Diag.log(TAG, "page: no list for v$installed ($it)") }
        }
    }

    fun diagnostics(): Map<String, String> = mapOf(
        "whatsNew.lastSeen" to (seen.value ?: "none"),
        "whatsNew.outcome" to lastOutcome,
        "whatsNew.list" to lastList,
    )

    private fun record(installed: AppVersion?, why: String): String {
        seen.value = installed?.toString()
        return "recorded ${seen.value} as seen: $why"
    }

    private suspend fun show(installed: AppVersion, lastSeen: AppVersion?): String {
        val changes = changesOf(installed)
            ?: return "nothing fetched that tells what is new in v$installed; will try next launch"
        val news = changes.newSince(lastSeen, installed, zone())
        if (news.told.isEmpty()) {
            return record(installed, "nothing to notice in v$installed (${news.unnoticed} unnoticed)")
        }
        mutableCard.value = WhatsNewCard(installed.toString(), news)
        return "showing the card for v$installed since ${lastSeen ?: "an unknown version"}: " +
            "${news.told.size} told, ${news.more} more, ${news.unnoticed} unnoticed"
    }

    private suspend fun changesOf(installed: AppVersion): List<NewChange>? {
        lists.kept()?.takeIf { it.version == installed }?.let {
            publish(it, "kept on this phone")
            return it.changes
        }
        return when (val lookup = lists.of(installed)) {
            is NewsLookup.Found -> lookup.list.also { publish(it, "fetched for the card") }.changes
            is NewsLookup.Unavailable -> {
                val instead = if (lookup.forGood) "asking for the release's notes" else "it may come at the next start"
                Diag.log(TAG, "no list for v$installed (${lookup.detail}); $instead")
                if (lookup.forGood) notesOf(installed) else null
            }
        }
    }

    private suspend fun notesOf(installed: AppVersion): List<NewChange>? =
        when (val lookup = source.byTag("v$installed")) {
            is ReleaseLookup.Found -> changesFromNotes(lookup.release.notes, installed)
            is ReleaseLookup.Unavailable -> null.also {
                Diag.log(TAG, "no notes for v$installed either (${lookup.detail})")
            }
        }

    private fun publish(list: NewsList, from: String) {
        val told = list.changes.count { it.words != null }
        lastList = "v${list.version}, $from: ${list.changes.size} changes, $told in plain words"
        Diag.log(TAG, "list of $lastList")
        newestShown = list.version == AppVersion.parse(installedName)
        mutablePage.update { it.copy(changes = list.changes, trouble = it.trouble.takeUnless { newestShown }) }
    }

    private companion object {
        const val TAG = "whatsnew"
        const val STOPPED = "it was stopped before it was done"
    }
}
