package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.UpnpXml
import com.dewijones92.totum.playback.cast.tv.TvFailure
import org.w3c.dom.Element
import org.xml.sax.SAXException
import java.net.URLDecoder

internal data class SentItem(
    val url: String,
    val metadata: String,
    val title: String,
    val by: String? = null,
    val mime: String? = null,
    val trouble: TvFailure? = null,
) {
    val refusal: Refusal? get() = trouble?.let { if (isAtAWebAddress(url)) Refusal.TYPE else Refusal.ADDRESS }

    override fun toString(): String = "SentItem($mime, trouble=$trouble)"

    companion object {
        fun read(url: String, metadata: String): SentItem {
            val item = described(metadata)
            fun said(name: String) = item?.let { UpnpXml.first(it, name) }?.textContent?.let(::oneLine)
            val resources = item?.let { UpnpXml.all(it, "res") }.orEmpty()
            val resource = resources.firstOrNull { it.textContent.trim() == url } ?: resources.firstOrNull()
            val mime = resource?.getAttribute("protocolInfo")?.split(':')?.getOrNull(2)?.trim()?.lowercase()
            val isPhoto = mime?.startsWith("image/") == true || "imageItem" in said("class").orEmpty()
            return SentItem(
                url = url,
                metadata = metadata,
                title = said("title") ?: nameIn(url),
                by = said("artist") ?: said("creator"),
                mime = mime?.takeIf { it.isNotEmpty() && it != "*" },
                trouble = when {
                    !isAtAWebAddress(url) -> TvFailure(TvFailure.Kind.NOT_TAKEN, "not at a web address")
                    isPhoto -> TvFailure(TvFailure.Kind.NOT_TAKEN, "a photo")
                    else -> null
                },
            )
        }

        private fun described(metadata: String): Element? {
            if (metadata.isBlank()) return null
            return try {
                UpnpXml.first(UpnpXml.parse(metadata).documentElement, "item")
            } catch (e: SAXException) {
                Diag.warn("tv-dlna", "dewidebug what the sender says about the item is not XML; it plays without it", e)
                null
            }
        }

        private fun nameIn(url: String): String {
            val last = url.substringBefore('?').substringBefore('#').trimEnd('/').substringAfterLast('/')
            val plain = runCatching { URLDecoder.decode(last, "UTF-8") }.getOrDefault(last)
            return oneLine(plain) ?: "Something without a name"
        }

        private fun oneLine(text: String): String? =
            text.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().take(TITLE_CHARS).ifEmpty { null }

        private fun isAtAWebAddress(url: String): Boolean =
            url.length <= ADDRESS_CHARS && url.none(Char::isISOControl) && WEB_ADDRESS.containsMatchIn(url)

        private val WEB_ADDRESS = Regex("^https?://[^/?#]", RegexOption.IGNORE_CASE)
        private const val TITLE_CHARS = 200
        private const val ADDRESS_CHARS = 8_192
    }
}
