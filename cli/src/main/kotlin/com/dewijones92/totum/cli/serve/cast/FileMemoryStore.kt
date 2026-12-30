package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.playback.cast.MemoryStore
import java.io.File
import java.io.IOException

/** What each device refused, and the sound chosen for it, kept through the restart that every update of the Pi is. */
internal class FileMemoryStore(private val file: File) : MemoryStore {

    override fun load(): String? = try {
        if (file.exists()) file.readText() else null
    } catch (e: IOException) {
        Diag.warn("cast", "dewidebug what devices refused before could not be read from ${file.name}", e)
        null
    }

    override fun save(text: String) = try {
        file.writeTextReplacing(text, ownerOnly = true)
    } catch (e: IOException) {
        Diag.warn("cast", "dewidebug what devices refused could not be kept in ${file.name}; a restart forgets it", e)
    }
}
