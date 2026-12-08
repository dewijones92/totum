package com.dewijones92.totum.ytdlp.contract

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** In-memory wheels for tests: a zip with just the entries the rescue logic reads. */
public object YtDlpWheels {

    /** A yt-dlp wheel whose own code insists on [requiresSolver], or one that names none when null. */
    public fun ytDlp(requiresSolver: String?): ByteArray = zip(
        "yt_dlp/__init__.py" to "",
        *(
            requiresSolver?.let {
                arrayOf("yt_dlp/extractor/youtube/jsc/_builtin/vendor/_info.py" to "VERSION = '$it'\nHASHES = {}\n")
            } ?: emptyArray()
            ),
    )

    public fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
