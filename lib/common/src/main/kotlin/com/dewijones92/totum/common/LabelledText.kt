package com.dewijones92.totum.common

import java.nio.charset.Charset

public object LabelledText {

    private const val TAG = "xml"
    private const val LOOK_IN = 1_024
    private val LABEL = Regex("""^\s*<\?xml\s[^>]*?\bencoding\s*=\s*["']([A-Za-z0-9._:\-]+)["']""")

    private class Mark(val bytes: ByteArray, val charset: Charset)

    private val MARKS = listOf(
        Mark(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()), Charsets.UTF_8),
        Mark(byteArrayOf(0xFE.toByte(), 0xFF.toByte()), Charsets.UTF_16BE),
        Mark(byteArrayOf(0xFF.toByte(), 0xFE.toByte()), Charsets.UTF_16LE),
    )

    public fun decode(bytes: ByteArray, namedBySender: Charset? = null): String {
        val mark = MARKS.firstOrNull { bytes.startsWith(it.bytes) }
        if (mark != null) return String(bytes, mark.bytes.size, bytes.size - mark.bytes.size, mark.charset)
        return String(bytes, namedBySender ?: namedByItself(bytes) ?: Charsets.UTF_8)
    }

    private fun ByteArray.startsWith(start: ByteArray): Boolean =
        size >= start.size && start.indices.all { this[it] == start[it] }

    private fun namedByItself(bytes: ByteArray): Charset? {
        val opening = String(bytes, 0, minOf(bytes.size, LOOK_IN), Charsets.ISO_8859_1)
        val label = LABEL.find(opening)?.groupValues?.get(1) ?: return null
        val charset = runCatching { Charset.forName(label) }.getOrNull()
        if (charset == Charsets.UTF_8) return charset
        val usable = charset?.takeUnless { it.name().startsWith("UTF-16") || it.name().startsWith("UTF-32") }
        Diag.log(
            TAG,
            "dewidebug an XML document of ${bytes.size} bytes says it is $label and its sender named no encoding; " +
                "read as ${(usable ?: Charsets.UTF_8).name()}",
        )
        return usable
    }
}
