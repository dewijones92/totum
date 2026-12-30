package com.dewijones92.totum.common.testing

import kotlin.random.Random

/** Made-up text full of things to redact and of things that nearly are, joined at random. */
public object AwkwardText {

    public val SECRETS: List<String> = listOf("made-up-device-token-4f3e2d1c0b", "made-up-search-key-99887766")
    public val NAMES: List<String> = listOf("Wren", "OK", "\u932B\u8239", "a.b", "Tin boat")
    public val HOSTS: List<String> = listOf("home.test", "totum.home.test", "localbox")

    public fun samples(count: Int, seed: Int): Sequence<String> {
        val random = Random(seed)
        fun <T> List<T>.pick(): T = this[random.nextInt(size)]
        return PIECES.asSequence() + generateSequence {
            buildString {
                repeat(random.nextInt(1, MOST_PIECES)) {
                    append(PIECES.pick())
                    append(JOINS.pick())
                }
            }
        }.take(count)
    }

    private const val MOST_PIECES = 6
    private const val HEX_40 = "0123456789abcdef0123456789abcdef01234567"

    private val JOINS = listOf(
        "", " ", "", ", ", "\n", "=", ":", "/", "?", "&", "#", ".", "-", "\"", "<", "\u017F",
        "\u212A",
    )

    private val PIECES = SECRETS + HOSTS + listOf(
        "HOME.test", "https://totum.HOME.test/fetch", "LOCALBOX",
        "token", "Token", "to\u212Aen", "api", "api_key", "API-KEY", "api\u212Aey", "pa\u017F\u017Fword",
        "\u017Fecret",
        "coo\u212Aie", "client_secret", "Authorization", "authorization: Basic abc", "X-Totum-Token",
        "Set-Cookie",
        "cookie", "bearer", "Bearer abcdefgh12345678.zz", "BEARER\tabcdefgh", "bearer short",
        "eyJhbGciOiJI.eyJzdWIiOiIx.sig",
        "eyJhbGciOiJI", "ya29.a0AfH6SMBxyz", "ya29", "YA29.a0", "1//0gAbCdEfGhIjKlMnOpQrStUvWx", "1//short",
        "1/",
        "AIzaSyA-1234567890abcdefghijklmnopqrstuv", "AIza", "sk-abcdefghijklmnopqrstuvwxyz", "sk-",
        "S\u212A-abc",
        "someone.name+tag@mail.example.com", "someone@", "@example.com", "a@b",
        "user:hunter2@files.example.org",
        "https://user:hunter2@files.example.org/a.mp3", "ftp://user:hunter2@files.example.org", "ftp://",
        "http://",
        "HTTPS://www.youtube.com/watch?v=abc&list=PL1&si=track", "https://youtu.be/abc?t=5&pot=zz",
        "http\u017F://x.test/?a=b",
        "https://pc.example.org/screen#key=abc123XYZ",
        "https://feeds.example.org/p.rss?auth=q1&v=1&sig=zz#frag",
        "https://example.org", "https://example.org/", "https://example.org/path",
        "magnet:?xt=urn:btih:$HEX_40&dn=Film",
        "magnet:", "MAGNET:?xt=1", "torrent:$HEX_40", "btih:$HEX_40", HEX_40, "x$HEX_40", HEX_40.uppercase(),
        HEX_40.drop(1),
        "abcdefghijklmnopqrstuvwxyzABCDEF", "abcdefghijklmnopqrstuvwxyzABCDE",
        "abcdefghij-klmnopqrst_uvwxyzABCDEF",
        "203.0.113.9:8443", "10.0.2.2", "1.2.3.4.5", "999.1.1.1", "1.2.3", "v1.2.3.4",
        "\u0661.\u0662.\u0663.\u0664", "1.2.3.\u0664",
        "fe80::1ff:fe23:4567:890a%wlan0", "FE80::1", "fe80:", "2001:db8:0:0:0:0:0:1", "1:2:3:4:5:6:7",
        "2001:db8::7", "[2001:DB8::a:7]:443", "::ffff:192.0.2.9", "::1", "::", "a::b", "Queue::add",
        "password=\"p q\"", "\"api_key\": \"k\\\"1\"", "\\\"secret\\\":\\\"s1\\\"", "cookie='c1", "token=true",
        "token=\"\"",
        "phone:audio:42.L21hZGUvdXA", "phone:video:g-7.", "phone", "home-file:audio:0a1b2c3d4e5f6071",
        "21:03:48.123",
        "key", "sig", "signature", "\u017Fig", "otp", "monkey", "S02E03", "12.5.2026", "<redacted>", "<secret>",
        "\$1", "\\",
        "Dvo\u0159\u00e1k", "\uD83C\uDFBE", "\uD83C", "\uFB05", "\u0130", "plain words", "", "\t", "\u00a0",
        "\r\n", "'", ";", ")", "%20",
        "Wren", "\"Wren\"", "\"\u932B\u8239\"", "\\\"OK\\\"", "\"axb\"", "\"a.b\"",
        "title=Wren, ", "Title=OK", "title=\"OK\"", "Tin boat",
    )
}
