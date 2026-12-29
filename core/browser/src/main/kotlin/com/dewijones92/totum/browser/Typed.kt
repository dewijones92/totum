package com.dewijones92.totum.browser

import java.net.URLEncoder

public sealed interface Typed {
    public data object Empty : Typed
    public data class Page(val address: PageAddress) : Typed
    public data class Search(val address: PageAddress) : Typed
    public data object NotForABrowser : Typed

    public companion object {
        private const val SEARCH = "https://duckduckgo.com/?q="
        private val OTHER_SCHEMES = setOf(
            "about", "android-app", "blob", "chrome", "content", "data", "file", "intent", "jar", "javascript",
            "market", "moz-extension", "resource", "view-source",
        )
        private val PORT = Regex("[^:]+:[0-9]{1,5}([/?#].*)?")

        public fun understand(typed: String): Typed {
            val text = typed.trim()
            val scheme = PageAddress.schemeOf(text)
            return when {
                text.isEmpty() -> Empty
                scheme == "http" || scheme == "https" -> PageAddress.read(text)?.let(::Page) ?: search(text)
                scheme in OTHER_SCHEMES -> NotForABrowser
                scheme != null && !PORT.matches(text) -> search(text)
                else -> placeIn(text)?.let(::Page) ?: search(text)
            }
        }

        private fun placeIn(text: String): PageAddress? {
            if (text.any(Char::isWhitespace)) return null
            val bare = PageAddress.read("https://$text") ?: return null
            val named = bare.host == "localhost" || PORT.matches(text) || bare.host.isAFullName()
            return when {
                !named -> null
                bare.isHome -> PageAddress.read("http://$text")
                else -> bare
            }
        }

        private fun String.isAFullName(): Boolean {
            if (startsWith('[')) return true
            val labels = split('.')
            if (labels.size < 2 || labels.any(String::isEmpty)) return false
            return if (HomeAddress.endsInANumber(this)) {
                labels.size == V4_PARTS && labels.all { it.toIntOrNull() != null }
            } else {
                labels.last().length >= 2
            }
        }

        private fun search(text: String): Typed {
            val address = PageAddress.read(SEARCH + URLEncoder.encode(text, "UTF-8"))
            return address?.let(::Search) ?: NotForABrowser
        }

        private const val V4_PARTS = 4
    }
}
