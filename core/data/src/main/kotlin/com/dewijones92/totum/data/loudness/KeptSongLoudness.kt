package com.dewijones92.totum.data.loudness

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.StatedLoudness
import com.dewijones92.totum.common.agreedLufs
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SongLoudness
import java.io.File
import java.io.IOException
import java.util.Locale

public class KeptSongLoudness(private val file: File, private val keep: Int = KEEP) : SongLoudness {

    private val known = load()

    override fun of(id: MediaItemId): Double? {
        val key = HttpUrl.parse(id.value)?.youTubeVideoId() ?: id.value
        return synchronized(known) { known[key] }
    }

    override fun learned(videoId: String, stated: List<StatedLoudness>, from: String) {
        val lufs = stated.agreedLufs()
        if (lufs == null) {
            val told = stated.mapNotNull { it.lufs }.distinct().joinToString { it.said() }.ifEmpty { "nothing" }
            val still = of(MediaItemId(videoId))?.said() ?: "unknown"
            Diag.log("loudness", "$videoId: $from says $told, so its level stays $still")
            return
        }
        val text = synchronized(known) {
            if (known[videoId] == lufs) return
            known.remove(videoId)
            known[videoId] = lufs
            while (known.size > keep) known.remove(known.keys.first())
            known.entries.joinToString("") { (id, level) -> "$id\t$level\n" }
        }
        Diag.log("loudness", "$videoId is ${lufs.said()} LUFS, says $from")
        try {
            synchronized(file) { file.writeTextReplacing(text) }
        } catch (failure: IOException) {
            Diag.warn("loudness", "the loudness of $videoId was not saved", failure)
        }
    }

    private fun load(): LinkedHashMap<String, Double> {
        val read = LinkedHashMap<String, Double>()
        try {
            if (file.exists()) {
                file.forEachLine { line ->
                    val lufs = line.substringAfter('\t', "").toDoubleOrNull()
                    if (lufs != null) read[line.substringBefore('\t')] = lufs
                }
            }
        } catch (failure: IOException) {
            Diag.warn("loudness", "the saved loudness of songs is unreadable, starting with none", failure)
        }
        return read
    }

    private fun Double.said(): String = "%.1f".format(Locale.ROOT, this)

    private companion object {
        const val KEEP = 2_000
    }
}
