package com.dewijones92.totum.common

import com.dewijones92.totum.common.testing.LongRuns
import com.dewijones92.totum.common.testing.QuotedAndShort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportRedactorTest {

    private val token = "d3v1ce-t0ken-9f8e7d6c"
    private val key = "prowl4rr-k3y-123456"
    private val redactor = ReportRedactor(
        secrets = listOf(token, key),
        hosts = listOf("home.example.org", "totum.home.example.org", "https://crashlog.home.example.org/ingest"),
    )

    @Test
    fun `a known secret is removed wherever it appears`() {
        val out = redactor.redact("sent header X-Foo=$token and again $token, key $key")

        assertFalse(out, token in out)
        assertFalse(out, key in out)
    }

    @Test
    fun `the home server address is removed in every form it is written`() {
        val out = redactor.redact(
            "GET https://totum.home.example.org/fetch/files?id=1, host HOME.EXAMPLE.ORG, " +
                "and https://crashlog.home.example.org/ingest",
        )

        assertFalse(out, "example.org" in out.lowercase())
        assertTrue(out, ReportRedactor.HOME_SERVER in out)
    }

    @Test
    fun `token-looking query parameters and fragments are removed even when unknown`() {
        val out = redactor.redact(
            "http://192.168.1.20:8080/screen#key=abc123XYZ and https://x.test/p?token=zzz999&b=1&api_key=qq11 " +
                "also token=yyy888 and ?b=2",
        )

        assertFalse(out, "abc123XYZ" in out)
        assertFalse(out, "zzz999" in out)
        assertFalse(out, "qq11" in out)
        assertFalse(out, "yyy888" in out)
        assertTrue(out, "?b=2" in out)
    }

    @Test
    fun `authorization headers and bearer tokens are removed to the end of the line`() {
        val out = redactor.redact("Authorization: Bearer abcdefgh12345678\nX-Totum-Token: someothervalue\nok")

        assertFalse(out, "abcdefgh12345678" in out)
        assertFalse(out, "someothervalue" in out)
        assertTrue(out, out.endsWith("ok"))
    }

    @Test
    fun `google tokens and jwts are removed`() {
        val out = redactor.redact(
            "ya29.a0AfH6SMBxyz-_123 and 1//0gAbCdEfGhIjKlMnOpQrStUvWx and eyJhbGciOiJI.eyJzdWIiOiIx.sig",
        )

        assertFalse(out, "ya29" in out)
        assertFalse(out, "1//0g" in out)
        assertFalse(out, "eyJ" in out)
    }

    @Test
    fun `email addresses are removed`() {
        val out = redactor.redact("signed in as someone.name+tag@mail.example.com today")

        assertFalse(out, "someone" in out)
        assertTrue(out, ReportRedactor.EMAIL in out)
    }

    @Test
    fun `ipv4 and ipv6 addresses are removed but versions and timestamps stay`() {
        val out = redactor.redact(
            "connect 10.0.2.2:5555 and 192.168.0.44. v0.1.823 at 21:03:48.123 build 1.2.3.4.5 " +
                "[2001:db8:0:0:0:0:0:1] fe80::1ff:fe23:4567:890a%wlan0",
        )

        assertFalse(out, "10.0.2.2" in out)
        assertFalse(out, "192.168.0.44" in out)
        assertFalse(out, "2001:db8" in out)
        assertFalse(out, "fe80" in out)
        assertTrue(out, "v0.1.823 at 21:03:48.123 build 1.2.3.4.5" in out)
    }

    @Test
    fun `a number that is not an address is left alone`() {
        assertEquals("version 300.400.500.600 stays", redactor.redact("version 300.400.500.600 stays"))
    }

    @Test
    fun `magnet links and long opaque strings are removed`() {
        val out = redactor.redact(
            "magnet:?xt=urn:btih:ABCDEF0123456789&dn=Film and id 0123456789abcdef0123456789abcdef01234567",
        )

        assertFalse(out, "btih" in out)
        assertFalse(out, "0123456789abcdef0123456789abcdef" in out)
    }

    @Test
    fun `credentials inside a url are removed`() {
        val out = redactor.redact("fetched https://user:hunter2@files.example.org/a.mp3")

        assertFalse(out, "hunter2" in out)
        assertTrue(out, "files.example.org" in out)
    }

    @Test
    fun `ordinary text and stack frames survive untouched`() {
        val text = "java.lang.IllegalStateException: queue was empty at com.dewijones92.totum.queue.PlaybackQueue.next"

        assertEquals(text, redactor.redact(text))
    }

    @Test
    fun `redacting twice gives the same answer`() {
        val once = redactor.redact("a@b.example.org $token 10.1.2.3 token=abc12345")

        assertEquals(once, redactor.redact(once))
    }

    @Test
    fun `a secret too short to be one is not used to cut the text up`() {
        assertEquals("a b c", ReportRedactor(secrets = listOf("a", "")).redact("a b c"))
    }

    @Test
    fun `the path of an address is cut, except where it names a video`() {
        val out = redactor.redact(
            "see https://feeds.example.net/private/keyinpath99/show.rss?auth=q1 and " +
                "https://www.youtube.com/watch?v=abcDEF12345&list=PL1&t=30&si=trackme and " +
                "https://youtu.be/abcDEF12345?t=5",
        )

        assertFalse(out, "keyinpath99" in out)
        assertFalse(out, "q1" in out)
        assertTrue(out, "https://feeds.example.net${ReportRedactor.PATH_REMOVED}" in out)
        assertTrue(out, "https://www.youtube.com/watch?v=abcDEF12345&list=PL1&t=30" in out)
        assertFalse(out, "trackme" in out)
        assertTrue(out, "https://youtu.be/abcDEF12345?t=5" in out)
    }

    @Test
    fun `a torrent id with its info hash is kept in both modes`() {
        val id = "torrent:0123456789abcdef0123456789abcdef01234567:12"

        assertEquals(id, redactor.redact(id))
        assertEquals(id, ReportRedactor(keepIdentifiers = true).redact(id))
    }

    @Test
    fun `identifier mode keeps ids that are addresses or guids but still cuts keys and secrets`() {
        val ids = ReportRedactor(secrets = listOf(token), hosts = listOf("home.example.org"), keepIdentifiers = true)
        val guid = "123e4567-e89b-12d3-a456-426614174000"
        val episode = "https://cdn.example.net/ep/42.mp3"

        assertEquals(guid, ids.redact(guid))
        assertEquals(episode, ids.redact(episode))
        assertEquals(
            "https://cdn.example.net/ep/42.mp3",
            ids.redact("https://cdn.example.net/ep/42.mp3?key=abc&sig=zz")
        )
        assertFalse(ids.redact("x $token y").contains(token))
        assertFalse(ids.redact("https://home.example.org/a").contains("home.example.org"))
        assertEquals(ReportRedactor.EMAIL, ids.redact("a.b@mail.example.org"))
        assertFalse(redactor.redact(guid).contains(guid))
    }

    @Test
    fun `the id of a file on the phone keeps its kind and number, wherever it stands`() {
        val path = "L21hZGUvdXAvVGluIGJvYXQubTRh"
        val expected = mapOf(
            "phone:audio:42.$path failed, then phone:video:7.$path." to "phone:audio:42 failed, then phone:video:7.",
            """{"itemId":"phone:photo:g-9.$path","n":1}""" to """{"itemId":"phone:photo:g-9","n":1}""",
            """{\"log\":\"a\nphone:audio:42.$path\"}""" to """{\"log\":\"a\nphone:audio:42\"}""",
            "id=phone%3Aaudio%3A42.$path" to "id=phone%3Aaudio%3A42",
        )
        val alone = listOf(
            "phone:audio:42",
            "it was phone:audio:42. Then",
            "home-file:audio:0a1b2c3d4e5f6071",
            "abcDEF12345",
            "jellyfin:0a1b2c3d",
            "torrent:0123456789abcdef0123456789abcdef01234567:12",
            "my phone.is here",
        )
        val picture = "https://phone-media.totum.invalid/audio/42"

        listOf(redactor, ReportRedactor(keepIdentifiers = true)).forEach { either ->
            expected.forEach { (given, clean) -> assertEquals(clean, either.redact(given)) }
            alone.forEach { assertEquals(it, either.redact(it)) }
        }
        assertEquals(picture, ReportRedactor(keepIdentifiers = true).redact("$picture.$path"))
    }

    @Test
    fun `shapes of secrets and the names of secret keys are recognised`() {
        assertTrue(ReportRedactor.looksSecret("here: ya29.a0AfH6SMBxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx"))
        assertTrue(ReportRedactor.looksSecret("hash 0123456789abcdef0123456789abcdef01234567 here"))
        assertFalse(ReportRedactor.looksSecret("torrent:0123456789abcdef0123456789abcdef01234567:3"))
        assertFalse(ReportRedactor.looksSecret("You have 13 starred items, nine played."))
        assertTrue(ReportRedactor.isSecretKey("homeServerToken"))
        assertTrue(ReportRedactor.isSecretKey("API-KEY"))
        assertFalse(ReportRedactor.isSecretKey("title"))
    }

    @Test
    fun `a word that only ends in sk is no secret, and a real key still is`() {
        assertFalse(ReportRedactor.looksSecret("ask-the-doctor-about-sleep"))
        assertFalse(ReportRedactor.looksSecret("https://example.org/task-list-for-the-long-week"))
        assertTrue(ReportRedactor.looksSecret("key=sk-abcdefghijklmnopqrstuvwx"))
        assertTrue(ReportRedactor.looksSecret("sk-abcdefghijklmnopqrstuvwx"))
    }

    @Test
    fun `a real key is seen straight after an escape in JSON or in an address`() {
        val key = "sk-abcdefghijklmnopqrstuvwx"
        for (before in listOf("""the key:\n""", """\t""", """\u003d""", "key%3D", "key_")) {
            assertTrue(before, ReportRedactor.looksSecret(before + key))
            assertFalse(before, redactor.redact(before + key).contains(key))
        }
    }

    @Test
    fun `keyed secrets are redacted with a colon or an equals sign`() {
        val out = redactor.redact(
            "password: hunter2hunter2 and AIzaSyA-1234567890abcdefghijklmnopqrstuv " +
                "sk-ant-api03-abcdefghijklmnopqrstuvwxyz",
        )

        assertFalse(out, "hunter2" in out)
        assertFalse(out, "AIza" in out)
        assertFalse(out, "sk-ant" in out)
    }

    @Test
    fun `shortened ipv6 addresses are removed in every place they are written`() {
        val out = redactor.redact(
            "to 2001:db8::7: refused, [2001:DB8::a:7]:443, /2001:db8:1::, addr:2001:db8::9, ::ffff:192.0.2.9, " +
                "abcd:ef::fade.",
        )

        listOf("2001", "192.0.2.9", "fade").forEach { assertFalse(out, it in out) }
        assertTrue(out, "to ${ReportRedactor.ADDRESS}: refused, [${ReportRedactor.ADDRESS}]:443" in out)
    }

    @Test
    fun `two colons that are not an address stay`() {
        val text = "Queue::add and a::b and std::__1::vector and :: and at 21:03:48.123"

        assertEquals(text, redactor.redact(text))
    }

    @Test
    fun `a short secret in quotes and a short address are removed, and what only looks like one stays`() {
        listOf(redactor, ReportRedactor(keepIdentifiers = true)).forEach { either ->
            QuotedAndShort.EXPECTED.forEach { (given, expected) ->
                assertEquals(expected, either.redact(given))
                assertEquals(expected, either.redact(expected))
            }
        }
    }

    @Test
    fun `a very long quoted secret is removed whole`() {
        QuotedAndShort.LONG.forEach { (given, expected) -> assertEquals(expected, redactor.redact(given)) }
    }

    @Test
    fun `every rule that takes a run of any length takes a very long one`() {
        listOf(false, true).forEach { keepIdentifiers ->
            val left = LongRuns.leftBy(ReportRedactor(keepIdentifiers = keepIdentifiers)::redact, keepIdentifiers)

            assertEquals(emptyList<String>(), left)
        }
    }

    @Test
    fun `a short name goes where it is told as a name, and the same word stays anywhere else`() {
        val named = ReportRedactor(names = listOf("Wren", "錫船", "Tin boat"))

        mapOf(
            "playing \"Wren\" by \"錫船\"" to "playing \"<secret>\" by \"<secret>\"",
            """{"said":"now \"Wren\"","title":"錫船"}""" to """{"said":"now \"<secret>\"","title":"<secret>"}""",
            "Media(title=Wren, id=3) then title=錫船" to "Media(title=<secret>, id=3) then title=<secret>",
            "context: (nextTitle=Wren, live=NO)" to "context: (nextTitle=<secret>, live=NO)",
            "a long one goes anywhere: Tin boat" to "a long one goes anywhere: <secret>",
        ).forEach { (given, expected) -> assertEquals(expected, named.redact(given)) }
        listOf(
            "A Wren sat in the garden, and Wren is a surname",
            "\"Wrens\" and \"A Wren\" and 'Wren' and title=Wrens, subtitle: Wren",
        ).forEach { assertEquals(it, named.redact(it)) }
    }

    @Test
    fun `without names a short word in quotes stays, and a short secret still changes nothing`() {
        val text = "playing \"Wren\", title=Wren, and Wren"

        assertEquals(text, redactor.redact(text))
        assertEquals(text, ReportRedactor(secrets = listOf("Wren")).redact(text))
    }

    @Test
    fun `an empty pair of quotes holds no secret`() {
        val text = "token=\"\", then {\"secret\":\"\",\"title\":\"ok\"}"

        assertEquals(text, redactor.redact(text))
    }
}
