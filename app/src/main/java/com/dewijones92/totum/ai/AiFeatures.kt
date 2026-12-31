package com.dewijones92.totum.ai

import android.content.Context
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.data.ai.AiTasks
import com.dewijones92.totum.data.ai.HttpAiJobs
import com.dewijones92.totum.data.ask.AskOutcome
import com.dewijones92.totum.data.ask.WhoseWords
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.digest.DigestService
import com.dewijones92.totum.data.digest.FileDigestStore
import com.dewijones92.totum.data.digest.InMemoryDigestStore
import com.dewijones92.totum.data.digest.PreSummariesApi
import com.dewijones92.totum.data.digest.PreSummariesClient
import com.dewijones92.totum.data.digest.PreSummaryRules
import com.dewijones92.totum.data.digest.PreSummarySync
import com.dewijones92.totum.data.morning.FileMorningFile
import com.dewijones92.totum.data.morning.InMemoryMorningFile
import com.dewijones92.totum.data.morning.MorningRun
import com.dewijones92.totum.data.morning.MorningStore
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.spoiler.FileShieldStore
import com.dewijones92.totum.data.spoiler.InMemoryShieldStore
import com.dewijones92.totum.data.spoiler.SpoilerAnswer
import com.dewijones92.totum.data.spoiler.SpoilerRequest
import com.dewijones92.totum.data.spoiler.SpoilerShield
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.notifications.HousekeepingNotifier
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient
import java.io.File

class AiFeatures(
    val spoilerShield: SpoilerShield,
    val digests: DigestService,
    val digestRuns: DigestRuns,
    val morningStore: MorningStore,
    val morningJob: MorningJob?,
    val preSummaries: PreSummarySync? = null,
) {
    companion object {
        fun fake(scope: CoroutineScope): AiFeatures {
            val digests = DigestService({ null }, InMemoryDigestStore())
            return AiFeatures(
                SpoilerShield(
                    store = InMemoryShieldStore(),
                    check = { AskOutcome.Failed("no home server in this container", WhoseWords.Totums) },
                    watched = { false },
                    scope = scope,
                ),
                digests,
                DigestRuns(digests, operations = null, scope = scope),
                MorningStore(InMemoryMorningFile()),
                null,
            )
        }
    }
}

internal fun homeAiJobs(c: AppContainer, client: OkHttpClient): HttpAiJobs? {
    val settings = c.appPreferences.settings.value
    val base = settings.homeServerBase.takeIf { it.isNotBlank() } ?: return null
    return HttpAiJobs(client, "https://${HomeServerHosts.app(base)}/fetch", {
        c.appPreferences.settings.value.tokenAt(base)
    })
}

internal fun homePreSummaries(c: AppContainer, client: OkHttpClient): PreSummariesApi? {
    val base = c.appPreferences.settings.value.homeServerBase.takeIf { it.isNotBlank() } ?: return null
    return PreSummariesClient(client, "https://${HomeServerHosts.app(base)}/fetch") {
        c.appPreferences.settings.value.tokenAt(base)
    }
}

internal suspend fun overnightCandidates(c: AppContainer): List<BackupItem> {
    val snapshot = c.queueStore.load()
    val queued = snapshot.longOnesToTell()
    val long = c.longOnes?.state?.value?.items.orEmpty().asSequence().mapNotNull { it.toPlayableOrNull() }
        .filter { it.item.isLongEnough() }.take(PreSummaryRules.MAX_CANDIDATES)
    val chosen = (queued + long).distinctBy { it.item.id }.take(
        PreSummaryRules.MAX_CANDIDATES
    ).map { it.toBackup() }.toList()
    Diag.log(
        "digest",
        "overnight candidates: ${snapshot.entries.size} queued item(s) scanned from place ${snapshot.place}, " +
            "${c.longOnes?.state?.value?.items?.size ?: 0} Long ones; ${chosen.size} long enough and chosen",
    )
    return chosen
}

/** What is still to come in the queue and long enough to be summarised by an AI in the night. */
internal fun QueueSnapshot.longOnesToTell(): List<PlayableItem> =
    entries.drop(maxOf(place, 0)).map { it.item }.itemsToTell()
        .filter { it.item.isLongEnough() }.take(PreSummaryRules.MAX_CANDIDATES)

private fun MediaItem.isLongEnough(): Boolean =
    (duration?.inWholeSeconds ?: 0L) >= PreSummaryRules.LONG_SECONDS

internal fun aiFeaturesOf(
    c: AppContainer,
    context: Context,
    client: OkHttpClient,
    filesDir: File,
    watched: (MediaItemId) -> Boolean,
): AiFeatures {
    val spoilers = SpoilerShield(
        store = FileShieldStore(File(filesDir, "spoiler-shield.json")),
        check = { batch ->
            val jobs = homeAiJobs(c, client)
            if (jobs == null) {
                Diag.warn("spoiler", "no home server is set up, so ${batch.size} title(s) cannot be checked")
                AskOutcome.Failed("❌ No home server", WhoseWords.Totums)
            } else {
                jobs.run(
                    AiTasks.SPOILER,
                    SpoilerRequest(batch),
                    SpoilerRequest.serializer(),
                    SpoilerAnswer.serializer(),
                )
            }
        },
        watched = watched,
        scope = c.applicationScope,
    )
    val digests = DigestService({ homeAiJobs(c, client) }, FileDigestStore(File(filesDir, "digests.json")))
    val morningStore = MorningStore(FileMorningFile(File(filesDir, "morning.json")))
    val forYouName = context.getString(R.string.for_you_playlist_name)
    val run = MorningRun(
        jobs = { homeAiJobs(c, client) },
        store = morningStore,
        taste = { appTaste(c) },
        have = { ownedTitles(c) },
        find = { pick, taste -> findPick(c.askCopies, c.podcastRepository, pick, taste) },
        replaceForYou = { items -> replaceForYou(c, forYouName, items) },
        titleOf = { entry -> if (entry.shielded) spoilers.safeTitleOf(entry.itemId) else entry.title },
    )
    val preSummaries = PreSummarySync(
        api = { homePreSummaries(c, client) },
        digests = digests,
        enabled = { morningStore.state.value.overnightSummaries },
        candidates = { overnightCandidates(c) },
    )
    return AiFeatures(
        spoilers,
        digests,
        DigestRuns(digests, c.operations, c.applicationScope),
        morningStore,
        MorningJob(context, run, HousekeepingNotifier(context)),
        preSummaries,
    )
}
