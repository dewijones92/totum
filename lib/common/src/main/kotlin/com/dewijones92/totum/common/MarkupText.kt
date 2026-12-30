package com.dewijones92.totum.common

/** The signs that XML and subtitles write as a name, such as `&amp;` for `&`. */
public object MarkupText {
    private val IN_XML = listOf("&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&apos;" to "'")

    private val ONLY_READ = listOf("&#39;" to "'", "&nbsp;" to " ", "&lrm;" to "", "&rlm;" to "")

    /** The & goes last, or `&amp;lt;`, which stands for the letters `&lt;`, would become `<`. */
    private val READ = ONLY_READ + IN_XML.reversed()

    public fun escape(text: String): String =
        IN_XML.fold(text) { sofar, (name, sign) -> sofar.replace(sign, name) }

    public fun plain(text: String): String =
        READ.fold(text) { sofar, (name, sign) -> sofar.replace(name, sign) }
}
