package com.dewijones92.totum.common.testing

/**
 * What the rules for a value in quotes, a short IPv6 address, a sign-in token and an email address give, on the JVM and
 * on Android's own engine.
 */
public object QuotedAndShort {

    public val EXPECTED: Map<String, String> = mapOf(
        """password="p q" ok""" to """password="<redacted>" ok""",
        """api_key: 'k1', ok""" to """api_key: '<redacted>', ok""",
        """password="it's fine" ok""" to """password="<redacted>" ok""",
        """secret='a "b" c' ok""" to """secret='<redacted>' ok""",
        """{"homeToken":"t1","title":"ok"}""" to """{"homeToken":"<redacted>","title":"ok"}""",
        """{"secret":"a\"b","title":"ok"}""" to """{"secret":"<redacted>","title":"ok"}""",
        """{"secret":"a\\","title":"ok"}""" to """{"secret":"<redacted>","title":"ok"}""",
        """{\"secret\":\"s1\",\"title\":\"ok\"}""" to """{\"secret\":\"<redacted>\",\"title\":\"ok\"}""",
        """{\\\"secret\\\":\\\"s1\\\",\\\"title\\\":\\\"ok\\\"}""" to
            """{\\\"secret\\\":\\\"<redacted>\\\",\\\"title\\\":\\\"ok\\\"}""",
        "token=\"\" and {\"secret\":\"\",\"title\":\"ok\"}" to "token=\"\" and {\"secret\":\"\",\"title\":\"ok\"}",
        "token=\"open\nnext line" to "token=\"<redacted>\nnext line",
        "to 2001:db8::7: refused, [2001:DB8::a:7]:443" to "to <address>: refused, [<address>]:443",
        "::ffff:192.0.2.9 and abcd:ef::fade." to "<address> and <address>.",
        "eyJabcde.eyJfghij. and eyJabcde.eyJfg.x and eyJab.abcde.x" to
            "<redacted> and <redacted> and eyJab.abcde.x",
        "eyJ.eyJabcde.fghij.k-l_m, eyJabcde.fghi.x" to "eyJ.<redacted>, eyJabcde.fghi.x",
        "a@b@c.example.com1 and .d+e%f@g.h.co.x. ok" to "a@<email>1 and <email>.x. ok",
        "a@b and @c.example and a@.example and a@b..example" to "a@b and @c.example and a@.example and a@b..example",
        "Queue::add and a::b and std::__1::vector and ::" to "Queue::add and a::b and std::__1::vector and ::",
    )

    /** About 200 KB in quotes: words, one unbroken run, an escaped quote every so often, and hardly anything else. */
    public val LONG: Map<String, String> = listOf(
        "ab ".repeat(LONG_CHARS / 3),
        "x".repeat(LONG_CHARS),
        ("x".repeat(98) + "\\\"").repeat(LONG_CHARS / 100),
        "Zq\\\"".repeat(LONG_CHARS / 4),
    ).associate { """{"token":"$it","title":"ok"}""" to """{"token":"<redacted>","title":"ok"}""" }

    private const val LONG_CHARS = 200_000
}
