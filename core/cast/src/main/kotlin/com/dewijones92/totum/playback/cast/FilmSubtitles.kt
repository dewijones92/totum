package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** The subtitle tracks that lie in a film on this device. They are saved in one pass, for the next cast. */
internal class FilmSubtitles(private val tools: MediaTools?) {

    private val preparing = ConcurrentHashMap.newKeySet<String>()

    /** With its own after the ones that lie beside it. One that has them already stays as it is. */
    fun addedTo(item: CastItem): CastItem {
        val film = item.wholeAddress()?.takeUnless { item.listening || it.startsWith("http") } ?: return item
        return item.copy(subtitles = addedTo(item, film))
    }

    fun addedTo(item: CastItem, videoUrl: String?): List<CastSubtitleSource> =
        item.subtitles + inside(videoUrl, item.mediaId).filter { own ->
            item.subtitles.none { it.location == own.location }
        }

    fun isBeingSaved(item: CastItem): Boolean =
        item.wholeAddress()?.let { File(CastStreamServer.pathOf(it)).path in preparing } == true

    private fun inside(videoUrl: String?, mediaId: String): List<CastSubtitleSource> {
        val tools = tools ?: return emptyList()
        if (videoUrl?.startsWith("http") == true) {
            Diag.log(
                "cast",
                "$mediaId: a streamed file's own subtitle tracks cannot be pulled out without reading all of it, " +
                    "so only sidecar subtitle files reach the TV",
            )
        }
        val onDisk = videoUrl?.takeIf { !it.startsWith("http") } ?: return emptyList()
        val file = File(CastStreamServer.pathOf(onDisk)).takeIf(EmbeddedSubtitles::supports) ?: return emptyList()
        if (!EmbeddedSubtitles.isDone(tools, file)) {
            if (preparing.add(file.path)) {
                Diag.log(
                    "cast",
                    "dewidebug $mediaId: the film's own subtitles are not saved yet (${file.name}); " +
                        "saving them now in one pass for the next cast",
                )
                Thread(
                    {
                        try {
                            EmbeddedSubtitles.prepare(tools, file)
                        } finally {
                            preparing.remove(file.path)
                        }
                    },
                    "embedded-subs"
                )
                    .start()
            }
            return emptyList()
        }
        return EmbeddedSubtitles.kept(tools, file).map { kept ->
            CastSubtitleSource(kept.file.path, kept.language, null)
        }.also { Diag.log("cast", "$mediaId: ${it.size} subtitle track(s) from the film itself") }
    }
}
