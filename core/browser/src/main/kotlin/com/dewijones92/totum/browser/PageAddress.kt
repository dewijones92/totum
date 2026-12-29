package com.dewijones92.totum.browser

public class PageAddress private constructor(
    public val whole: String,
    public val scheme: String,
    public val host: String,
) {
    public val isEncrypted: Boolean get() = scheme == "https"

    public val isHome: Boolean get() = HomeAddress.isHome(host)

    public val site: String get() = host.removePrefix("www.")

    override fun equals(other: Any?): Boolean = other is PageAddress && other.whole == whole

    override fun hashCode(): Int = whole.hashCode()

    override fun toString(): String = "an address"

    public companion object {
        private const val MOST_LETTERS = 32_768
        private val SCHEME = Regex("([a-zA-Z][a-zA-Z0-9+.-]*):.*", RegexOption.DOT_MATCHES_ALL)
        private val WEB = setOf("http", "https")
        private val HOST = Regex("""\[[0-9a-fA-F:.]+]|[^\s\[\]:@%<>"'`{}|^\\,;()*]+""")

        public fun read(raw: String?): PageAddress? {
            val whole = raw.orEmpty().trim()
            val scheme = schemeOf(whole)?.takeIf { it in WEB } ?: return null
            val rest = whole.substring(scheme.length + 1)
            if (!rest.startsWith("//") || whole.length > MOST_LETTERS || whole.any { it.isISOControl() }) return null
            val host = hostOf(rest.drop(2).takeWhile { it !in "/?#\\" }) ?: return null
            return PageAddress(whole, scheme, host)
        }

        public fun schemeOf(raw: String): String? = SCHEME.matchEntire(raw.trim())?.groupValues?.get(1)?.lowercase()

        private fun hostOf(authority: String): String? {
            val hostAndPort = authority.substringAfterLast('@')
            val port = hostAndPort.substringAfterLast(']').substringAfter(':', "")
            val host = if (port.isEmpty()) hostAndPort.removeSuffix(":") else hostAndPort.removeSuffix(":$port")
            return host.takeIf { HOST.matches(it) && port.all { digit -> digit in '0'..'9' } }?.lowercase()
        }
    }
}
