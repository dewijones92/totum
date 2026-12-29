package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/** The facts of the downloads on the disk (ADR 346), without what is only true while a download runs. */
internal class DownloadFactsFile(
    private val file: File,
    private val replaceText: (String) -> Unit = file::writeTextReplacing,
) {
    fun read(): Map<MediaItemId, DownloadFacts> = runCatching {
        if (!file.exists()) return emptyMap()
        FORMAT.decodeFromString(ALL, file.readText()).entries.associate { (id, kept) ->
            MediaItemId(id) to kept.asFacts()
        }
    }.onFailure { Diag.warn("download", "dewidebug the facts of the downloads are not readable; starting afresh", it) }
        .getOrDefault(emptyMap())

    fun write(all: Map<MediaItemId, DownloadFacts>) {
        val written = all.entries.associate { (id, known) -> id.value to known.copy(pace = null, tries = null).kept() }
        runCatching {
            file.parentFile?.mkdirs()
            replaceText(FORMAT.encodeToString(ALL, written))
        }.onFailure { Diag.warn("download", "dewidebug the facts of ${written.size} download(s) were not written", it) }
    }

    companion object {
        const val NAME = "download-facts.json"
        private val FORMAT = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }
        private val ALL = MapSerializer(String.serializer(), KeptFacts.serializer())
    }
}
