package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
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
    private var askedFor: KaraokeSongId? = null
    private var making: Pair<KaraokeSongId, Job>? = null

    /** On the main thread, like every call here. */
    fun start(scope: CoroutineScope) {
        scope.launch { karaoke.settings.collect { player.setVolumes(it.heard) } }
        scope.launch {
            player.playing.collect { item ->
                val song = item?.let(KaraokeIds::parse) ?: return@collect
                val gaveUp = _states.value[song].let { it is PartsState.Failed || it is PartsState.Stopped }
                val wanted = karaoke.settings.value.volumes != null && !gaveUp
                if (wanted && !player.playsParts(item)) prepare(song, scope, asked = false)
            }
        }
    }

    /** Before [song] starts, so that it starts with its parts when they are here already. */
    suspend fun beforeItStarts(song: KaraokeSongId) {
        val wanted = karaoke.settings.value.volumes != null || askedFor == song
        val kept = if (wanted) keptOf(song) else null
        player.offer(KaraokeIds.id(song), kept)
    }

    /** A person looks at the volumes of [song], so that its parts are fetched on mobile data too. */
    fun lookAt(song: KaraokeSongId, scope: CoroutineScope) {
        askedFor = song
        if (!player.playsParts(KaraokeIds.id(song))) prepare(song, scope, asked = true)
    }

    fun playsParts(item: MediaItemId): Boolean = player.playsParts(item)

    fun set(volumes: TrackVolumes?) = karaoke.setVolumes(volumes)

    private fun prepare(song: KaraokeSongId, scope: CoroutineScope, asked: Boolean) {
        val busy = making?.takeIf { it.second.isActive }
        if (busy?.first == song) return
        busy?.second?.cancel()
        making = song to scope.launch { bring(song, asked) }
    }

    private suspend fun bring(song: KaraokeSongId, asked: Boolean) {
        val tracks = karaoke.withParts.value[song] ?: return
        val item = KaraokeIds.id(song)
        val file = keptOf(song) ?: run {
            if (!asked && metered()) {
                Diag.log("karaoke", "dewidebug the parts of ${item.value} are not fetched: mobile data")
                return
            }
            make(song, tracks) ?: return
        }
        player.offer(item, file)
        say(song, PartsState.Here)
        if (!player.playsParts(item)) player.startAgain(item)
    }

    private suspend fun make(song: KaraokeSongId, tracks: KaraokeTracks): File? {
        var file: File? = null
        say(song, PartsState.Coming(0f))
        try {
            operations.track("karaoke-parts", OperationKind.SONG_PARTS, label) { progress ->
                val made = maker.make(tracks) { share ->
                    say(song, PartsState.Coming(share))
                    progress.report(step = (share * PERCENT).toInt(), steps = PERCENT)
                }
                when (made) {
                    is MadeTracks.Ready -> OperationEnd.Done(1).also { file = made.file }
                    is MadeTracks.Failed -> {
                        say(song, PartsState.Failed(made.why))
                        OperationEnd.Failed(made.why.name)
                    }
                }
            }
        } finally {
            if (file == null && _states.value[song] is PartsState.Coming) say(song, PartsState.Stopped)
        }
        return file
    }

    private suspend fun keptOf(song: KaraokeSongId): File? = withContext(Dispatchers.IO) {
        karaoke.withParts.value[song]?.let(maker::kept)
    }

    private fun say(song: KaraokeSongId, state: PartsState) {
        // One song at a time: what was said of an earlier one is old by now.
        _states.value = mapOf(song to state)
    }

    private companion object {
        const val PERCENT = 100
    }
}
