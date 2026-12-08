package com.dewijones92.totum.ytdlp.rescue

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/** The challenge-solver library (yt-dlp-ejs) a yt-dlp release needs, and which versions it will accept. Pure. */
public object YtDlpSolver {

    public const val PROJECT: String = "yt-dlp-ejs"

    private const val INFO_ENTRY = "jsc/_builtin/vendor/_info.py"
    private const val METADATA_ENTRY = ".dist-info/METADATA"
    private val infoVersion = Regex("""(?m)^VERSION\s*=\s*['"]([^'"]+)['"]""")
    private val metadataPin = Regex("""(?mi)^Requires-Dist:\s*yt-dlp-ejs\s*==\s*([0-9A-Za-z.]+)""")
    private const val SIGNIFICANT_SEGMENTS = 2

    /** The solver version a yt-dlp wheel insists on: what its own code checks, else what its metadata pins. */
    public fun requiredBy(wheel: ByteArray): String? {
        var fromCode: String? = null
        var fromMetadata: String? = null
        ZipInputStream(ByteArrayInputStream(wheel)).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                when {
                    entry.name.endsWith(INFO_ENTRY) ->
                        fromCode = infoVersion.find(zip.readBytes().decodeToString())?.groupValues?.get(1)
                    entry.name.endsWith(METADATA_ENTRY) ->
                        fromMetadata = metadataPin.find(zip.readBytes().decodeToString())?.groupValues?.get(1)
                }
            }
        }
        return fromCode ?: fromMetadata
    }

    /** yt-dlp accepts a solver library of the same major.minor as the one it was built for. */
    public fun accepts(required: String, available: String): Boolean {
        val wanted = significant(required) ?: return false
        return wanted == significant(available)
    }

    private fun significant(version: String): List<Int>? {
        if (version.firstOrNull()?.isDigit() != true) return null
        val segments = version.split('.').take(SIGNIFICANT_SEGMENTS)
        val numbers = segments.map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        return numbers + List(SIGNIFICANT_SEGMENTS - numbers.size) { 0 }
    }
}
