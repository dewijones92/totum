package com.dewijones92.totum.common.testing

/**
 * About 600 KB for each part of a rule that takes a run of any length. An engine that finds this too much says
 * "no match", so only a look at what is left shows it. The size matters: by our reading Android's engine
 * has 8 MB for its notes and needs at least 16 bytes for each, so only a run of over 500 KB shows every rule that takes
 * a note for each character.
 */
public object LongRuns {

    private const val PIECE = "ZqZqZqZq"
    private const val HEX_PIECE = "0a0a0a0a"
    private const val VALUE = "sesame"
    private const val PIECES = 75_000
    private const val SHOWN = 40
    private const val LAST_LINE = "\nlast line"
    private val RUN = PIECE.repeat(PIECES)
    private val HEX_RUN = HEX_PIECE.repeat(PIECES)
    private val SPACES = " ".repeat(PIECES * PIECE.length)
    private val SLASHES = "\\".repeat(PIECES * PIECE.length)

    /** For the rules both kinds of redactor have, and the ones of a state dump. Made when asked, to hold no memory. */
    private fun identifiersKept() = listOf(
        "phone:audio:42.$RUN",
        "token=$RUN",
        "api_key: $RUN",
        "${RUN}_token=$VALUE",
        "token$RUN=$VALUE",
        "token$SPACES=$SPACES$VALUE",
        "token$SPACES=$SPACES\"$VALUE\"",
        "token=$SLASHES\"$VALUE$SLASHES\"",
        "token=$SLASHES$VALUE",
        "https://feeds.example.org/p.rss?x=$RUN",
        "https://feeds.example.org/p.rss#$RUN",
        "page?sig=$RUN",
        "https://user:$RUN@files.example.org/a.mp3",
        "https://$RUN:$VALUE@files.example.org/a.mp3",
        "Authorization: $RUN",
        "Authorization$SPACES:$SPACES$VALUE",
        "Bearer $RUN",
        "Bearer$SPACES$RUN",
        "ya29.$RUN",
        "1//$RUN",
        "eyJ$RUN.$RUN.$RUN",
        "AIza$RUN",
        "sk-$RUN",
        "$RUN@mail.example.org",
        "someone@$RUN.example.org",
        "someone@mail.$RUN",
        "fe80::${HEX_RUN.chunked(4).joinToString(":")}",
        "fe80::1%$RUN",
        "2001:db8::1%$RUN",
        "id $HEX_RUN",
    )

    private fun textOnly() = listOf(
        "magnet:?xt=$RUN",
        "https://files.example.org/$RUN",
        "id $RUN",
    )

    /** The start of each text of which something is left that should have gone, or whose last line went with it. */
    public fun leftBy(redact: (String) -> String, keepIdentifiers: Boolean): List<String> =
        (if (keepIdentifiers) identifiersKept() else identifiersKept() + textOnly()).filterNot { text ->
            val cleaned = redact(text + LAST_LINE)
            cleaned.endsWith(LAST_LINE) && cleaned != text + LAST_LINE && VALUE !in cleaned && !holdsARun(cleaned, text)
        }.map { it.take(SHOWN) }

    /** The name of a secret stays, however long, so a run there is no failure. */
    private fun holdsARun(cleaned: String, text: String): Boolean =
        VALUE !in text && listOf(PIECE, HEX_PIECE, HEX_PIECE.chunked(4).joinToString(":")).any { it in cleaned }
}
