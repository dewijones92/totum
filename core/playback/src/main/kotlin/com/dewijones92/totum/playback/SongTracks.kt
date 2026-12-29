package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.extractors.SONG_TRACKS_ENDING
import com.dewijones92.totum.karaoke.TrackVolumes
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The songs whose parts lie ready on this phone, and how loud each part is (ADR 322). The address of an item stays the
 * page's own, so a TV or a loudspeaker that takes the song over gets the page's file and never this one.
 */
public object SongTracks {
    /** By this end of its name the reader knows such a file. */
    public const val FILE_ENDING: String = SONG_TRACKS_ENDING

    private val files = ConcurrentHashMap<String, File>()
    private val playing = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    public var volumes: TrackVolumes = TrackVolumes.AS_ON_THE_PAGE

    /** From its next start on, [item] takes its sound from [file]; from the page's own file when that is null. */
    public fun offer(item: MediaItemId, file: File?) {
        if (file == null) files.remove(item.value) else files[item.value] = file
    }

    /** Whether [item] took its sound from its parts when it was last started here. */
    public fun plays(item: MediaItemId): Boolean = item.value in playing

    internal fun soundFor(mediaId: String): File? {
        val file = files[mediaId]?.takeIf { it.isFile }
        if (file == null) playing.remove(mediaId) else playing.add(mediaId)
        if (file != null) Diag.log("karaoke", "dewidebug $mediaId takes its sound from its parts, $volumes")
        return file
    }
}
