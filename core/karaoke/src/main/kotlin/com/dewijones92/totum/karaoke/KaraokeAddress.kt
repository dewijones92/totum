package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.HttpUrl
import java.net.URI

/** The page as the owner typed it, with or without `https://` and the last slash. */
public object KaraokeAddress {
    public const val INDEX: String = "songs/index.json"

    public fun parse(typed: String): HttpUrl? {
        val text = typed.trim().substringBefore('#').substringBefore('?').takeIf { it.isNotEmpty() } ?: return null
        val whole = if ("://" in text) text else "https://$text"
        val folder = if (whole.endsWith(".html", ignoreCase = true)) whole.substringBeforeLast('/') else whole
        return HttpUrl.parse(folder.trimEnd('/') + "/")
    }

    public fun indexOf(page: HttpUrl): HttpUrl = HttpUrl.of(page.value + INDEX)

    /** What must not be readable in a report: the address without its scheme, and its host. */
    public fun secretsIn(typed: String): List<String> {
        val page = parse(typed) ?: return listOf(typed.trim()).filter { it.isNotEmpty() }
        val said = listOfNotNull(page.value.substringAfter("://").trimEnd('/'), page.host)
        return (said + said.map { it.lowercase() }).distinct()
    }
}

/** An address in a file of the page is relative to that file, and stays on the page's own host. */
internal fun HttpUrl.follow(relative: String): HttpUrl? {
    if (relative.isBlank() || relative.startsWith("/") || ':' in relative) return null
    val there = runCatching { URI(value).resolve(relative).normalize() }.getOrNull() ?: return null
    return HttpUrl.parse(there.toString())?.takeIf { it.host == host }
}
