package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** The player of this phone, as the volumes of a song need it. */
interface SongPlayer {
    /** What plays on this phone; null while it is paused or another device plays. */
    val playing: Flow<MediaItemId?>
    fun offer(item: MediaItemId, file: File?)
    fun playsParts(item: MediaItemId): Boolean
    fun setVolumes(volumes: TrackVolumes)

    /** Starts [item] again at its place, if it still plays here and is not paused. */
    suspend fun startAgain(item: MediaItemId)
}

/** Where nothing plays. */
object NoSongPlayer : SongPlayer {
    override val playing: Flow<MediaItemId?> = emptyFlow()
    override fun offer(item: MediaItemId, file: File?) = Unit
    override fun playsParts(item: MediaItemId) = false
    override fun setVolumes(volumes: TrackVolumes) = Unit
    override suspend fun startAgain(item: MediaItemId) = Unit
}

sealed interface PartsState {
    data class Coming(val share: Float) : PartsState
    data object Here : PartsState
    data class Failed(val why: TracksProblem) : PartsState
    data object Stopped : PartsState
}

/**
 * How loud the singer, the piano and the guide are (ADR 322). The page's own mix plays at once. Meanwhile the parts are
 * fetched, and then they take its place. That is only done for a person who has changed a volume or looks at them.
 */
class SongVolumes(
    private val karaoke: Karaoke,
    private val maker: SongTracksMaker,
    private val player: SongPlayer,
    private val operations: Operations,
    private val metered: () -> Boolean,
    private val label: String,
) {
    private val _states = MutableStateFlow<Map<KaraokeSongId, PartsState>>(emptyMap())
    val states: StateFlow<Map<KaraokeSongId, PartsState>> = _states.asStateFlow()

    @Volatile
    private var lookedAt: KaraokeSongId? = null
    private var making: Making? = null

    /** What was set when the finger came down on a slider; null when none is on one. */
    private var held: KaraokeSettings? = null
    private val following = Mutex()

    private class Making(val song: KaraokeSongId) {
        lateinit var job: Job
    }

    /** On the main thread, like every call here. */
    fun start(scope: CoroutineScope) {
        scope.launch { karaoke.settings.collect { player.setVolumes(it.heard) } }
        val changed = karaoke.settings.map { it.volumes != null }.distinctUntilChanged()
        scope.launch {
            combine(player.playing, changed) { item, _ -> item }.collect { item ->
                val song = item?.let(KaraokeIds::parse) ?: return@collect
                val gaveUp = _states.value[song].let { it is PartsState.Failed || it is PartsState.Stopped }
                if (isWanted(song) && !gaveUp && !player.playsParts(item)) {
                    prepare(song, scope, asked = false)
                } else {
                    scope.launch { followTheSinger(song) }
                }
            }
        }
    }

    /** Somebody changed a volume, or looked at those of [song]: it may have been paused then, and plays on now. */
    private fun isWanted(song: KaraokeSongId) = karaoke.settings.value.volumes != null || lookedAt == song

    /** Before [song] starts, so that it starts with its parts when they are here already. */
    suspend fun beforeItStarts(song: KaraokeSongId) {
        val kept = if (isWanted(song)) keptOf(song) else null
        player.offer(KaraokeIds.id(song), kept)
    }

    /** A person looks at the volumes of [song], so that its parts are fetched on mobile data too. */
    fun lookAt(song: KaraokeSongId, scope: CoroutineScope) {
        lookedAt = song
        held = null
        if (!player.playsParts(KaraokeIds.id(song))) prepare(song, scope, asked = true)
    }

    fun playsParts(item: MediaItemId): Boolean = player.playsParts(item)

    /** Whether [item] plays from a file of the page that is not the one for the singer as it is chosen now. */
    fun playsTheOtherFile(item: MediaItemId): Boolean =
        !player.playsParts(item) && KaraokeIds.parse(item)?.let(karaoke::hasAnotherFileNow) == true

    /** Each step of a finger on a slider. Until [letGo] the singer comes back as loud as before the first step. */
    fun set(volumes: TrackVolumes?) {
        val before = held ?: karaoke.settings.value.also { held = it }
        karaoke.setVolumes(volumes, singerBackAt = before.voiceOfTheSinger)
    }

    fun letGo(song: KaraokeSongId, scope: CoroutineScope) {
        held = null
        scope.launch { followTheSinger(song) }
    }

    /**
     * Without its parts only the page's other file takes the singer away, or brings one back. A page that does not
     * answer is asked once for each choice, and not again each time the song plays on after it had to load.
     */
    private suspend fun followTheSinger(song: KaraokeSongId) = following.withLock {
        val item = KaraokeIds.id(song)
        val partsAreComing = making?.let { it.song == song && it.job.isActive } == true
        val isDue = playsTheOtherFile(item) && !karaoke.wasAskedForIt(song)
        if (isDue && held == null && !partsAreComing) {
            Diag.log("karaoke", "dewidebug ${item.value} has no parts here; singer=${karaoke.settings.value.singer}")
            player.startAgain(item)
        }
    }

    private fun prepare(song: KaraokeSongId, scope: CoroutineScope, asked: Boolean) {
        val busy = making?.takeIf { it.job.isActive }
        if (busy?.song == song) return
        busy?.job?.cancel()
        val mine = Making(song)
        mine.job = scope.launch(start = CoroutineStart.LAZY) { mine.bring(asked) }
        mine.job.invokeOnCompletion { scope.launch { followTheSinger(song) } }
        synchronized(this) {
            making = mine
            // It is cancelled for another song, and nobody gave it up: it may begin by itself when it plays again.
            if (busy != null) _states.value -= busy.song
        }
        mine.job.start()
    }

    private suspend fun Making.bring(asked: Boolean) {
        val tracks = karaoke.withParts.value[song] ?: return
        val item = KaraokeIds.id(song)
        val file = keptOf(song) ?: run {
            if (!asked && metered()) {
                Diag.log("karaoke", "dewidebug the parts of ${item.value} are not fetched: mobile data")
                return
            }
            make(tracks) ?: return
        }
        player.offer(item, file)
        say(PartsState.Here)
        if (!player.playsParts(item)) player.startAgain(item)
    }

    private suspend fun Making.make(tracks: KaraokeTracks): File? {
        var file: File? = null
        say(PartsState.Coming(0f))
        try {
            operations.track("karaoke-parts", OperationKind.SONG_PARTS, label) { progress ->
                val made = maker.make(tracks) { share ->
                    say(PartsState.Coming(share))
                    progress.report(step = (share * PERCENT).toInt(), steps = PERCENT)
                }
                when (made) {
                    is MadeTracks.Ready -> OperationEnd.Done(1).also { file = made.file }
                    is MadeTracks.Failed -> {
                        say(PartsState.Failed(made.why))
                        OperationEnd.Failed(made.why.name)
                    }
                }
            }
        } finally {
            if (file == null && _states.value[song] is PartsState.Coming) say(PartsState.Stopped)
        }
        return file
    }

    private suspend fun keptOf(song: KaraokeSongId): File? = withContext(Dispatchers.IO) {
        karaoke.withParts.value[song]?.let(maker::kept)
    }

    /** Of the newest one only: an older one, which was cancelled, can come to its end after the newer one began. */
    private fun Making.say(state: PartsState) = synchronized(this@SongVolumes) {
        if (making === this) _states.value += song to state
    }

    private companion object {
        const val PERCENT = 100
    }
}
