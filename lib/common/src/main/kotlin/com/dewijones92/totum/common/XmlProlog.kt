package com.dewijones92.totum.common

internal class XmlProlog(private val text: String, private val doctype: SafeXml.Doctype) {

    private var at = if (text.startsWith(BYTE_ORDER_MARK)) 1 else 0
    private var seenDoctype = false

    fun refusal(): String? {
        while (true) {
            skipWhitespace()
            val stopped = when {
                at >= text.length -> return null
                text.startsWith("<?", at) -> skipPast("<?", "?>", "a processing instruction")
                text.startsWith("<!--", at) -> skipPast("<!--", "-->", "a comment")
                startsDoctype() -> doctypeRefusal()
                text.startsWith("<!", at) -> "it has an unexpected <! construct before the root element"
                startsRoot() -> return null
                else -> "it has content before the root element"
            }
            if (stopped != null) return stopped
        }
    }

    private fun skipWhitespace() {
        while (at < text.length && text[at] in XML_WHITESPACE) at++
    }

    private fun skipPast(opener: String, terminator: String, what: String): String? {
        val end = text.indexOf(terminator, at + opener.length)
        if (end < 0) return "$what before the root element is never closed"
        at = end + terminator.length
        return null
    }

    private fun startsDoctype(): Boolean =
        text.regionMatches(at, DOCTYPE_OPEN, 0, DOCTYPE_OPEN.length, ignoreCase = true) &&
            text.getOrNull(at + DOCTYPE_OPEN.length)?.let { it in XML_WHITESPACE } == true

    private fun startsRoot(): Boolean = text[at] == '<' && text.getOrNull(at + 1)?.let(::isNameStart) == true

    private fun isNameStart(c: Char): Boolean = c.isLetter() || c == '_' || c == ':' || c.code > ASCII_MAX

    private fun doctypeRefusal(): String? {
        if (doctype == SafeXml.Doctype.REFUSE) return "it carries a DOCTYPE"
        if (seenDoctype) return "it carries more than one DOCTYPE"
        seenDoctype = true
        var quote: Char? = null
        var cursor = at + DOCTYPE_OPEN.length
        while (cursor < text.length) {
            val c = text[cursor]
            when {
                quote != null -> if (c == quote) quote = null
                c == '"' || c == '\'' -> quote = c
                c == '[' -> return "its DOCTYPE has an internal subset"
                c == '>' -> {
                    at = cursor + 1
                    return null
                }
            }
            cursor++
        }
        return "its DOCTYPE is never closed"
    }

    private companion object {
        const val BYTE_ORDER_MARK = '﻿'
        const val DOCTYPE_OPEN = "<!DOCTYPE"
        const val XML_WHITESPACE = " \t\r\n"
        const val ASCII_MAX = 0x7F
    }
}
