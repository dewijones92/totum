package com.dewijones92.totum.labels

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.data.ai.AiTasks
import com.dewijones92.totum.data.ai.HttpAiJobs
import com.dewijones92.totum.data.ask.AskOutcome
import com.dewijones92.totum.data.ask.WhoseWords
import com.dewijones92.totum.data.labels.voices.VoicesAnswer
import com.dewijones92.totum.data.labels.voices.VoicesAsker
import com.dewijones92.totum.data.labels.voices.VoicesNotes
import com.dewijones92.totum.data.labels.voices.VoicesRequest
import com.dewijones92.totum.data.labels.voices.VoicesSources
import com.dewijones92.totum.data.network.LinkHealth
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.sponsorblock.SegmentLookup
import com.dewijones92.totum.data.transcript.TranscriptLoader
import com.dewijones92.totum.data.transcript.TranscriptResult
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.isKaraoke
import com.dewijones92.totum.domain.isOnThisPhone
import com.dewijones92.totum.domain.keptOnTheHomeServer
import com.dewijones92.totum.domain.showKey
import com.dewijones92.totum.domain.statedFeed
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.video.VideoResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** Where the words of an item come from. The captions are asked for on the background lane of the one gate. */
class SpokenWords(
    private val transcripts: TranscriptLoader,
    private val resolver: () -> VideoResolver,
    private val savedTracks: (MediaItemId) -> List<SubtitleTrack>,
) {
    suspend fun saved(item: PlayableItem): TranscriptResult.Loaded? {
        val tracks = savedTracks(item.item.id)
        if (!transcripts.savedAvailability(tracks, ENGLISH).available) return null
        return transcripts.forSaved(item.item.id.value, tracks, ENGLISH) as? TranscriptResult.Loaded
    }

    suspend fun fetch(item: PlayableItem): TranscriptResult = withContext(PoliteGate.background()) {
        val id = item.item.id.value
        when (item.handle.pillar) {
            MediaKind.VIDEO -> resolver().resolve(item, "who talks")
                ?.let { transcripts.forVideo(id, it.subtitles, ENGLISH) }
                ?: TranscriptResult.Failed("the look-up of its captions did not resolve")
            MediaKind.PODCAST -> item.item.showKey()?.value?.let(HttpUrl::parse)
                ?.let { transcripts.forEpisode(id, it) }
                ?: TranscriptResult.None("the episode names no feed")
        }
    }

    private companion object {
        const val ENGLISH = "en"
    }
}

class WhoTalksAtHome(
    private val words: SpokenWords,
    private val settings: () -> AppPreferences.Settings,
    private val sponsorBlock: suspend (videoId: String, kinds: Set<SkipCategory>) -> SegmentLookup,
    private val jobs: () -> HttpAiJobs?,
    private val link: () -> LinkHealth,
) : VoicesSources {
    override fun whyNotNow(): String? {
        val now = settings()
        val connection = link()
        return when {
            !now.askWhoTalks -> "switched off"
            now.homeServerBase.isBlank() || now.homeServerToken.isBlank() -> "not signed in to a home server"
            !connection.online -> "no connection"
            connection.metered -> "on mobile data"
            else -> null
        }
    }

    override suspend fun saved(item: PlayableItem): TranscriptResult.Loaded? = words.saved(item)

    override suspend fun fetch(item: PlayableItem): TranscriptResult = words.fetch(item)

    override suspend fun sections(item: PlayableItem): SegmentLookup {
        val video = (item.handle as? PlayHandle.Video)?.watchUrl?.youTubeVideoId()
        val ofTheShow = item.item.showKey()?.let { settings().sourceSkips[it] }
            ?.segmentsFor(item.item.duration?.inWholeMilliseconds).orEmpty()
        val found = video?.let { sponsorBlock(it, SkipCategory.entries.toSet()) }
        return when (found) {
            is SegmentLookup.Unavailable -> found
            is SegmentLookup.Answered -> SegmentLookup.Answered(found.segments + ofTheShow)
            null -> SegmentLookup.Answered(ofTheShow)
        }
    }

    override suspend fun ask(request: VoicesRequest): AskOutcome<VoicesAnswer> =
        jobs()?.run(AiTasks.VOICES, request, VoicesRequest.serializer(), VoicesAnswer.serializer())
            ?: AskOutcome.Failed("no home server is set up", WhoseWords.Totums)
}

/** What can have a transcript, from the place in the queue on. What is only the owner's own is never among it. */
internal fun QueueSnapshot.toAskWhoTalks(): List<PlayableItem> =
    entries.drop(maxOf(place, 0)).map { it.item }.filter { it.canHaveATranscript() }

internal val MediaItem.isTheOwnersOwn: Boolean get() = keptOnTheHomeServer || isOnThisPhone || isKaraoke

private fun PlayableItem.canHaveATranscript(): Boolean = !item.isTheOwnersOwn && when (handle.pillar) {
    MediaKind.VIDEO ->
        item.contentKind != MediaContentKind.LIVE &&
            (handle as? PlayHandle.Video)?.watchUrl?.youTubeVideoId() != null
    MediaKind.PODCAST -> item.statedFeed() != null
}

/**
 * Asks again when the queue moves on, when [changes] of the settings or the connection make it possible, and when the
 * home server had its rest. Always a while after that, so that browsing and the start of the app come first, and one
 * round at a time, so a connection that comes and goes starts no more of them. All of it runs on [work] and not where
 * [scope] does, which is the main thread: a transcript can be hours of talk.
 */
fun VoicesAsker.followQueue(
    queue: StateFlow<QueueSnapshot>,
    changes: Flow<*>,
    scope: CoroutineScope,
    work: CoroutineContext = Dispatchers.Default,
) {
    scope.launch(work) {
        readNotes()
        val next = queue.map { now -> now.toAskWhoTalks().map { it.item.id } }
        combine(next, changes.map { mayAsk() }, ::Pair)
            .distinctUntilChanged()
            .conflate()
            .collect {
                do {
                    delay(SETTLE_MS)
                    round { queue.value.toAskWhoTalks() }
                    val rest = restsFor()
                    delay(rest)
                } while (rest.isPositive())
            }
    }
}

/** Notes each refusal of YouTube as it happens: one can be over before the next item, and the app can be killed. */
fun VoicesNotes.noteRefusals(
    refusals: Flow<Long>,
    scope: CoroutineScope,
    work: CoroutineContext = Dispatchers.Default,
) {
    scope.launch(work) { refusals.collect { refused(it) } }
}

private const val SETTLE_MS = 60_000L
