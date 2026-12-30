package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.HttpUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** A piece of sound as its decoder gave it: [samples] of all [channels] in turn. */
public class DecodedSound(public val samples: ShortArray, public val channels: Int, public val sampleRate: Int)

public sealed interface MadeTracks {
    public data class Ready(val file: File) : MadeTracks
    public data class Failed(val why: TracksProblem) : MadeTracks
}

public enum class TracksProblem { NOT_FETCHED, NOT_DECODED, NO_ROOM }

/**
 * Fetches the parts of a song once and lays them side by side in one file (ADR 322). The file is large, about 21 MB
 * for each minute, so only those of the last few songs are kept.
 */
public class SongTracksMaker(
    private val dir: File,
    private val ending: String,
    private val fetch: suspend (HttpUrl) -> ByteArray?,
    private val decode: suspend (ByteArray) -> DecodedSound?,
    private val room: (File) -> Long = File::getUsableSpace,
) {
    private val oneAtATime = Mutex()

    /** The file of [song] if it is here, and it is then the last one to be cleared. */
    public fun kept(song: KaraokeTracks): File? =
        fileOf(song).takeIf { it.length() == FourTracks.bytesFor(song.samples) }
            ?.also { it.setLastModified(System.currentTimeMillis()) }

    /**
     * [onShare] hears how much of the work is done, from 0 to 1. One that was cancelled can still be at work for a
     * while. The next one waits for its end, because both write to the same half-made file.
     */
    public suspend fun make(song: KaraokeTracks, onShare: (Float) -> Unit): MadeTracks =
        withContext(Dispatchers.IO) { oneAtATime.withLock { makeAlone(song, onShare) } }

    private suspend fun makeAlone(song: KaraokeTracks, onShare: (Float) -> Unit): MadeTracks {
        kept(song)?.let { return MadeTracks.Ready(it) }
        dir.mkdirs()
        clear(keep = KEEP - 1)
        if (room(dir) < FourTracks.bytesFor(song.samples) + SPARE_BYTES) return MadeTracks.Failed(TracksProblem.NO_ROOM)
        val half = File(dir, fileOf(song).name + HALF)
        return try {
            val problem = FourTracksWriter(half, song.sampleRate, song.samples).use { it.fill(song, onShare) }
            when {
                problem != null -> MadeTracks.Failed(problem)
                half.renameTo(fileOf(song)) -> MadeTracks.Ready(fileOf(song))
                else -> MadeTracks.Failed(TracksProblem.NO_ROOM)
            }
        } catch (_: IOException) {
            MadeTracks.Failed(TracksProblem.NO_ROOM)
        } finally {
            half.delete()
        }
    }

    /** Piece by piece, so that no more than one of each part is in memory. */
    private suspend fun FourTracksWriter.fill(song: KaraokeTracks, onShare: (Float) -> Unit): TracksProblem? {
        val all = song.tracks.sumOf { it.pieces.size }
        var done = 0
        for (index in 0 until song.tracks.maxOf { it.pieces.size }) {
            val now = song.tracks.filter { index < it.pieces.size }
            val fetched = coroutineScope {
                now.map { track -> async { fetch(track.pieces[index].address) } }.map { it.await() }
            }
            now.zip(fetched).forEach { (track, bytes) ->
                currentCoroutineContext().ensureActive()
                val sound = decode(bytes ?: return TracksProblem.NOT_FETCHED)
                currentCoroutineContext().ensureActive()
                val cut = sound?.takeIf { it.sampleRate == song.sampleRate }?.cutTo(track, track.pieces[index])
                put(
                    part = track.part,
                    sound = cut ?: return TracksProblem.NOT_DECODED,
                    channels = sound.channels,
                    from = track.pieces[index].from,
                    before = track.pieces.getOrNull(index - 1)?.end ?: track.pieces[index].from,
                )
                onShare(++done / all.toFloat())
            }
        }
        return null
    }

    /** Files that another app or a stopped run left half made go too. */
    private fun clear(keep: Int) {
        val (half, whole) = dir.listFiles().orEmpty().partition { it.name.endsWith(HALF) }
        (half + whole.sortedByDescending { it.lastModified() }.drop(keep)).forEach { it.delete() }
    }

    private fun fileOf(song: KaraokeTracks) = File(dir, song.name() + ending)

    /** From the addresses, which change with the sound; as a digest, because they are private. */
    private fun KaraokeTracks.name(): String {
        val pieces = tracks.flatMap { track -> track.pieces.map { "${track.part} ${it.from} ${it.address.value}" } }
        val digest = MessageDigest.getInstance("SHA-256").digest(pieces.joinToString("\n").toByteArray())
        return digest.take(NAME_BYTES).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val KEEP = 4
        const val HALF = ".half"
        const val NAME_BYTES = 16
        const val SPARE_BYTES = 200L shl 20
    }
}

/**
 * The page's rule: a decoder that already took the silence at the start away gives exactly the promised length. Any
 * other still has it, and it is cut here. Silence after the promised length is left out.
 */
internal fun DecodedSound.cutTo(track: KaraokeTrack, piece: TrackPiece): ShortArray? {
    val frames = samples.size / channels
    val from = if (frames == piece.samples) 0 else track.cutAtStart
    if (frames < from + piece.samples) return null
    return samples.copyOfRange(from * channels, (from + piece.samples) * channels)
}
