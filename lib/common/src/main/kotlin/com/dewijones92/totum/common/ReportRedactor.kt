package com.dewijones92.totum.common

/**
 * [names] are private and can be ordinary words. A long one goes wherever it stands, as a secret does. A short one goes
 * only where it is told as a name: alone in quotes, or as a `title=`. Anywhere else it stays.
 */
public class ReportRedactor(
    secrets: Collection<String> = emptyList(),
    hosts: Collection<String> = emptyList(),
    private val keepIdentifiers: Boolean = false,
    names: Collection<String> = emptyList(),
) {

    private val shortNames = names.map { it.trim() }.filter { it.length in 1 until MIN_SECRET }.toSet()

    private val secretsByLength = (secrets + names).map { it.trim() }.filter { it.length >= MIN_SECRET }
        .distinct().sortedByDescending { it.length }

    private val hostsByLength = hosts.map { it.trim().removePrefix("https://").removePrefix("http://").trimEnd('/') }
        .filter { it.length >= MIN_HOST }.distinct().sortedByDescending { it.length }

    private val rules: List<Rule> = if (keepIdentifiers) IDENTIFIER_RULES else TEXT_RULES

    public fun redact(text: String): String {
        var out = text
        secretsByLength.forEach { out = out.replace(it, SECRET) }
        if (shortNames.isNotEmpty()) {
            out = TOLD_AS_A_NAME.replace(out) { if (it.value in shortNames) SECRET else it.value }
        }
        hostsByLength.forEach { host ->
            if ('.' !in host || '.' in out) out = out.replace(host, HOME_SERVER, ignoreCase = true)
        }
        var glance = TextGlance(out)
        rules.forEach { rule ->
            if (glance.mayHold(rule.needs)) {
                val cleaned = rule.clean(out)
                if (cleaned != out) {
                    out = cleaned
                    glance = TextGlance(out)
                }
            }
        }
        return out
    }

    /**
     * On a long text Android's engine can find nothing and say nothing. Only a class in brackets may be repeated
     * without a limit, and only as `[…]*` or `[…]+`: not `\s*`, not a group, and not `[…]{20,}`, which is written
     * `[…]{20}[…]*`. What needs more is read by code ([QuotedSecrets], [LongShapes]). `LongRuns` checks it.
     */
    private class Rule(val needs: Needs, val clean: (String) -> String) {
        constructor(regex: Regex, needs: Needs, transform: (MatchResult) -> String) :
            this(needs, { text -> regex.replace(text, transform) })

        constructor(regex: Regex, needs: Needs, replacement: String) :
            this(regex, needs, { match -> expand(match, replacement) })
    }

    public companion object {
        public const val SECRET: String = "<secret>"
        public const val HOME_SERVER: String = "<home-server>"
        public const val EMAIL: String = "<email>"
        public const val ADDRESS: String = "<address>"
        public const val LINK: String = "<link removed>"
        public const val REDACTED: String = "<redacted>"
        public const val PATH_REMOVED: String = "/…"

        private const val MIN_SECRET = 6
        private const val MIN_HOST = 4

        private val TOLD_AS_A_NAME =
            Regex("""(?<=")[^"\\\r\n]{1,5}(?=\\?")|(?<=[tT]itle=)[^",;)\]\r\n]{1,5}(?=[,;)\]\r\n]|\z)""")

        private const val OCTET_MAX = 255
        private const val OCTETS = 4
        private const val IPV6_COLONS = 7
        private const val TWO_GROUPS = 2
        private const val LONG_TOKEN = 32
        private const val HEX_ID = 40
        private const val SCHEME = 1
        private const val HOST = 2
        private const val REST = 3

        private const val NAMES_A_SECRET = "token|secret|password|passwd|api[_-]?key|authorization|cookie"

        private val QUOTED = QuotedSecrets(NAMES_A_SECRET, REDACTED)

        private const val SHORT_IPV6 =
            """(?i)(?<!\w)(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?::""" +
                """(?:(?:[0-9a-f]{1,4}:){0,6}(?:[0-9]{1,3}(?:\.[0-9]{1,3}){3}|[0-9a-f]{1,4}))?(?:%[\w]+)?(?!\w)"""

        private val VIDEO_HOSTS = listOf("youtube.com", "youtu.be", "youtube-nocookie.com")
        private val SAFE_PARAMS = setOf("v", "list", "t", "index")

        private val PARAMETER_NAMES = listOf(
            "token", "access_token", "refresh_token", "id_token", "key", "api_key", "apikey", "secret",
            "password", "passwd", "pwd", "auth", "authorization", "sig", "signature", "sapisid", "cookie",
            "pot", "po_token", "otp",
        )

        private val SECRET_KEY = Regex(
            "(?i)(token|secret|passw|credential|authoriz|api[_-]?key|apikey|cookie|bearer|signature|refresh|" +
                "private[_-]?key|access[_-]?key|session[_-]?id)",
        )

        public fun isSecretKey(name: String): Boolean = SECRET_KEY.containsMatchIn(name)

        public fun looksSecret(text: String): Boolean = SHAPES.any { it.containsMatchIn(text) } ||
            HEX_SECRET.containsMatchIn(text)

        private val GROUP_REFERENCE = Regex("""\$(\d)""")

        private fun expand(match: MatchResult, replacement: String): String =
            replacement.replace(GROUP_REFERENCE) { ref -> match.groupValues[ref.groupValues[1].toInt()] }

        private fun address(match: MatchResult): String =
            if (match.groupValues.drop(1).take(OCTETS).all { it.toInt() <= OCTET_MAX }) ADDRESS else match.value

        /** `a::b` can be code; with a digit in it, or a third group, it is an address. */
        private fun shortAddress(match: MatchResult): String {
            val groups = match.value.substringBefore('%').split(':').count { it.isNotEmpty() }
            return if (groups > TWO_GROUPS || match.value.any { it in '0'..'9' }) ADDRESS else match.value
        }

        private fun isVideoHost(host: String): Boolean {
            val bare = host.substringBefore(':').lowercase()
            return VIDEO_HOSTS.any { bare == it || bare.endsWith(".$it") }
        }

        private fun safeQuery(query: String): String =
            query.split('&').filter { pair -> pair.substringBefore('=') in SAFE_PARAMS }.joinToString("&")

        private fun keepVideoParts(match: MatchResult): String {
            val scheme = match.groupValues[SCHEME]
            val host = match.groupValues[HOST]
            val rest = match.groupValues[REST]
            val path = rest.substringBefore('?').substringBefore('#')
            val query = rest.substringAfter('?', "").substringBefore('#')
            val kept = safeQuery(query)
            return "$scheme://$host$path" + if (kept.isEmpty()) "" else "?$kept"
        }

        private fun cutAddress(match: MatchResult): String {
            val host = match.groupValues[HOST]
            val rest = match.groupValues[REST]
            return if (isVideoHost(host)) {
                keepVideoParts(match)
            } else {
                "${match.groupValues[SCHEME]}://$host" + if (rest.isEmpty() || rest == "/") rest else PATH_REMOVED
            }
        }

        private fun trimQuery(match: MatchResult): String {
            val host = match.groupValues[HOST]
            val rest = match.groupValues[REST]
            if (!rest.contains('?') && !rest.contains('#')) return match.value
            val path = rest.substringBefore('?').substringBefore('#')
            val kept = safeQuery(rest.substringAfter('?', "").substringBefore('#'))
            return "${match.groupValues[SCHEME]}://$host$path" + if (kept.isEmpty()) "" else "?$kept"
        }

        private val ADDRESS_IN_TEXT = Regex("""(?i)\b(https?)://([^\s/?#"']*)([^\s"'<>]*)""")

        private val HEX_ID_AFTER_TORRENT =
            """(?<!torrent:)(?<!btih:)(?<![A-Za-z0-9])[A-Fa-f0-9]{$HEX_ID}[A-Fa-f0-9]*(?![A-Za-z0-9])"""

        private val HEX_SECRET = Regex(HEX_ID_AFTER_TORRENT)

        /**
         * An `sk-` key, but not a word that ends in "sk" ("ask-the-doctor…"). In JSON or in an address the key can
         * come straight after an escape (`\n`, `%3D`) whose last character is a letter or a digit too.
         */
        private const val SK_KEY =
            """(?:(?<![A-Za-z0-9])|(?<=\\[bfnrt])|(?<=\\u[0-9A-Fa-f]{4})|(?<=%[0-9A-Fa-f]{2}))""" +
                """sk-[A-Za-z0-9_-]{20}[A-Za-z0-9_-]*"""

        private val SHAPES = listOf(
            Regex("""(?i)bearer[\s]+[A-Za-z0-9._~+/=-]{8,}"""),
            Regex("""eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{4,}"""),
            Regex("""ya29\.[A-Za-z0-9._-]{16,}"""),
            Regex("""1//[A-Za-z0-9._-]{20,}"""),
            Regex("""AIza[A-Za-z0-9_-]{30,}"""),
            Regex(SK_KEY),
            Regex("""://[^/\s:@]+:[^/\s@]+@"""),
        )

        private val SECRET_WORDS = listOf("token", "secret", "password", "passwd", "api", "authorization", "cookie")

        /** The id of a file on the phone, or its picture's address: what follows the number goes. */
        private const val PHONE_FILE =
            """(phone(?:-media\.totum\.invalid)?(?::|/|%3[Aa])(?:video|audio|photo)(?::|/|%3[Aa])[A-Za-z0-9_-]+)""" +
                """\.[A-Za-z0-9_-]+"""

        private val SHARED_RULES: List<Rule> = listOf(
            Rule(Regex(PHONE_FILE), Needs(".", words = listOf("phone")), "$1"),
            Rule(Regex("""(?i)(https?|ftp)://[^\s/@:"'<>]+:[^\s/@"'<>]+@"""), Needs(":/@"), "$1://"),
            Rule(
                Regex(
                    """(?i)(authorization|x-totum-token|proxy-authorization|cookie|set-cookie)""" +
                        """([\s]*[:=][\s]*)[^\r\n]+"""
                ),
                Needs(colonOrEquals = true, words = listOf("authorization", "x-totum-token", "cookie")),
                "$1$2$REDACTED",
            ),
            Rule(
                Regex("""(?i)\bbearer[\s]+[A-Za-z0-9._~+/=-]{8}[A-Za-z0-9._~+/=-]*"""),
                Needs(words = listOf("bearer")),
                "Bearer $REDACTED",
            ),
            Rule(Regex("""\bya29\.[A-Za-z0-9_-]+"""), Needs(".", words = listOf("ya29.")), REDACTED),
            Rule(
                Regex("""\b1//[A-Za-z0-9_-]{20}[A-Za-z0-9_-]*"""),
                Needs("/", words = listOf("1//")),
                REDACTED,
            ),
            Rule(Needs(".", words = listOf("eyj"))) { text -> LongShapes.signedTokensOut(text, REDACTED) },
            Rule(Regex("""\bAIza[A-Za-z0-9_-]{30}[A-Za-z0-9_-]*"""), Needs(words = listOf("aiza")), REDACTED),
            Rule(Regex(SK_KEY), Needs(words = listOf("sk-")), REDACTED),
            Rule(Needs(colonOrEquals = true, words = SECRET_WORDS), QUOTED::takenOutOf),
            Rule(
                Regex(
                    """(?i)\b((?:[\w-]*(?:$NAMES_A_SECRET)[\w-]*)[\s]*[:=][\s]*)""" +
                        """(?!<redacted>|\\{1,64}["'])[^\s,;"'&<]+"""
                ),
                Needs(colonOrEquals = true, words = SECRET_WORDS),
                "$1$REDACTED",
            ),
        )

        private val CONTACT_RULES: List<Rule> = listOf(
            Rule(Needs("@.")) { text -> LongShapes.emailsOut(text, EMAIL) },
            Rule(Regex("""(?i)\bfe80::[0-9a-f:]+(%[\w]+)?"""), Needs(":", words = listOf("fe80::")), ADDRESS),
            Rule(
                Regex("""(?i)\b(?:[0-9a-f]{1,4}:){$IPV6_COLONS}[0-9a-f]{1,4}\b"""),
                Needs(":") { text -> text.count { it == ':' } >= IPV6_COLONS },
                ADDRESS,
            ),
            Rule(Regex(SHORT_IPV6), Needs(":", words = listOf("::")), ::shortAddress),
            Rule(
                Regex("""(?<![\w.])(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})(?![\w.]*\d)(?::\d{1,5})?"""),
                Needs(".") { text -> dotsBetweenDigits(text) >= OCTETS - 1 },
                ::address,
            ),
        )

        private val PARAMETER_RULE = Rule(
            Regex("""(?i)(?<![A-Za-z0-9])(${PARAMETER_NAMES.joinToString("|")})=([^&\s"'#<>;,)\]]+)"""),
            Needs("=", words = PARAMETER_NAMES),
            "$1=$REDACTED",
        )

        private val TEXT_RULES: List<Rule> = buildList {
            add(Rule(Regex("""(?i)magnet:\?[^\s"'<>]+"""), Needs(":", words = listOf("magnet:?")), LINK))
            addAll(SHARED_RULES)
            add(Rule(ADDRESS_IN_TEXT, Needs(":/", words = listOf("http")), ::cutAddress))
            add(PARAMETER_RULE)
            addAll(CONTACT_RULES)
            add(
                Rule(
                    Regex(
                        "(?<!torrent:)(?<!btih:)(?<![A-Za-z0-9_-])" +
                            "[A-Za-z0-9_-]{$LONG_TOKEN}[A-Za-z0-9_-]*(?![A-Za-z0-9_-])"
                    ),
                    Needs { text -> hasRun(text, LONG_TOKEN) { isAsciiLetterOrDigit(it) || it == '-' || it == '_' } },
                    REDACTED,
                )
            )
        }

        private val IDENTIFIER_RULES: List<Rule> = buildList {
            addAll(SHARED_RULES)
            add(Rule(ADDRESS_IN_TEXT, Needs(":/", queryOrFragment = true, words = listOf("http")), ::trimQuery))
            add(PARAMETER_RULE)
            addAll(CONTACT_RULES)
            add(Rule(HEX_SECRET, Needs { text -> hasRun(text, HEX_ID, ::isHexDigit) }, REDACTED))
        }
    }
}
