package com.dewijones92.totum.data.testing

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.ask.state.AppStateInputs
import com.dewijones92.totum.data.ask.state.ListenFact
import com.dewijones92.totum.data.ask.state.StatFact
import com.dewijones92.totum.data.backup.Backup
import com.dewijones92.totum.data.backup.BackupGroup
import com.dewijones92.totum.data.backup.BackupPlaylist
import com.dewijones92.totum.data.backup.BackupProgress
import com.dewijones92.totum.data.backup.BackupSubscription
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.zip.GZIPInputStream
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds

@Suppress("MagicNumber", "TooManyFunctions")
public class LargeLibrary(seed: Int = 349, private val scale: Double = 1.0) {

    private val random = Random(seed)
    private var awkwardAt = 0

    public val secrets: List<String> = listOf("made-up-device-token-4f3e2d1c0b", "made-up-search-key-99887766")
    public val hosts: List<String> = listOf("home.test", "totum.home.test", "totumauth.home.test", "crashlog.home.test")

    private val awkward: List<String> = listOf(
        "device ${secrets[0]} said hello",
        "x${secrets[1]}y",
        "GET https://totum.HOME.test/fetch/files?id=1&token=abcdef123456",
        "Authorization: Bearer abcdefgh12345678.zz",
        "X-Totum-Token : someothervalue\nnext line stays",
        "set-cookie=SID=abcdef; Path=/",
        "bearer abcdefgh12345678",
        "eyJhbGciOiJI.eyJzdWIiOiIx.sig-part",
        "ya29.a0AfH6SMBxyz-_1234567890",
        "1//0gAbCdEfGhIjKlMnOpQrStUvWx",
        "AIzaSyA-1234567890abcdefghijklmnopqrstuv",
        "sk-ant-api03-abcdefghijklmnopqrstuvwxyz",
        "someone.name+tag@mail.example.com wrote this",
        "from 203.0.113.9:8443 to 10.0.2.2",
        "fe80::1ff:fe23:4567:890a%wlan0 and 2001:db8:0:0:0:0:0:1",
        "https://user:hunter2@files.example.org/a.mp3",
        "ftp://user:hunter2@files.example.org/a.mp3",
        "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Film",
        "id 0123456789abcdef0123456789abcdef01234567 ends",
        "https://pc.example.org/screen#key=abc123XYZ",
        "https://feeds.example.org/p.rss?auth=q1&v=1&sig=zz#frag",
        "https://media.example.org/a.mp4?totumToken=retired-1&b=2",
        "https://media.example.org/a.mp4?b=2&totumToken=retired-2",
        "https://media.example.org/a.mp4?totumToken=retired-3&totumToken=retired-4",
        "Dvo\u0159\u00e1k \u2014 to\u212Aen: kelvin-sign-secret",
        "pa\u017F\u017Fword: long-s-secret",
        "\uD83C\uDFBE set point \uD83D\uDD25 3:2 | 12.5.2026",
        "half a pair \uD83C alone",
        "quote \" slash \\ tab\t null\u0001 end",
        "client_secret=\"in double quotes\" api-key:'in single quotes'",
        "S02E03 at 21:03:48.123 build 1.2.3.4.5",
        "http://[2001:db8::1]:8080/path?key=1",
    )

    /** Part of every secret or address planted in [awkward] that the rules are meant to take out. */
    public val planted: List<String> = secrets + listOf(
        "abcdef123456",
        "abcdefgh12345678",
        "someothervalue",
        "SID=abcdef",
        "eyJhbGciOiJI",
        "a0AfH6SMBxyz",
        "0gAbCdEfGhIjKlMnOpQrStUvWx",
        "SyA-1234567890abcdefghijklmnopqrstuv",
        "sk-ant-api03",
        "someone.name",
        "tag@mail",
        "203.0.113.9",
        "10.0.2.2",
        "fe23:4567:890a",
        "2001:db8:0:0:0:0:0:1",
        "hunter2",
        "id 0123456789abcdef",
        "abc123XYZ",
        "auth=q1",
        "sig=zz",
        "retired-1",
        "retired-2",
        "retired-3",
        "retired-4",
        "path?key=1",
        "2001:db8::1",
        "in double quotes",
        "in single quotes",
        "dropped by its name",
        "made-up-access-value",
    )

    /** Taken out on Android only, where the rules also match letters that fold to `k` and `s`. */
    public val plantedInOtherLetters: List<String> = listOf("kelvin-sign-secret", "long-s-secret")

    public fun keysInAddresses(inputs: AppStateInputs): Set<String> {
        val texts = inputs.backup.subscriptions.map { it.url } + inputs.events.map { it.message } +
            inputs.stats.map { it.detail }
        return texts.flatMap { text -> KEY_IN_ADDRESS.findAll(text).map { it.groupValues[1] } }.toSet()
    }

    private fun size(full: Int): Int = (full * scale).toInt().coerceAtLeast(awkward.size)

    private fun chars(alphabet: String, count: Int): String =
        buildString(count) { repeat(count) { append(alphabet[random.nextInt(alphabet.length)]) } }

    private fun words(count: Int): String = List(count) { WORDS[random.nextInt(WORDS.size)] }.joinToString(" ")

    private fun oneIn(times: Int): Boolean = random.nextInt(times) == 0

    private fun nextAwkward(): String = awkward[awkwardAt++ % awkward.size]

    private fun title(): String = when {
        oneIn(60) -> nextAwkward()
        oneIn(6) -> "${words(4)}: ${words(3)} S0${random.nextInt(1, 9)}E${random.nextInt(10, 24)}"
        oneIn(4) -> "${words(3)} \u2013 ${words(3)} \uD83C\uDFBE | ${words(2)}"
        else -> words(random.nextInt(4, 12))
    }

    private val channels: List<BackupSubscription> = List(size(1_000)) {
        val address = "https://www.youtube.com/channel/UC${chars(ID, 22)}"
        BackupSubscription(address, words(2), address, "channel", NOW - it * HOUR_MS)
    }

    private val podcasts: List<BackupSubscription> = List(size(640)) {
        val address = "https://feeds.example.org/${chars(LOWER, 12)}/show-$it.rss?key=${chars(ID, 20)}"
        BackupSubscription(address, words(3), address, "podcast", NOW - it * HOUR_MS, words(2))
    }

    private fun video(): PlayableItem {
        val id = chars(ID, 11)
        val channel = channels[random.nextInt(channels.size)]
        return item(id, "ytfeed:SUBSCRIPTIONS", channel, "https://i.ytimg.com/vi/$id/hq720.jpg?sqp=${chars(ID, 24)}")
    }

    private fun episode(): PlayableItem {
        val show = podcasts[random.nextInt(podcasts.size)]
        val media = "https://cdn.example.org/${chars(LOWER, 8)}/${chars(LOWER, 14)}.mp3?updated=${random.nextInt()}"
        val id = if (oneIn(3)) media else "${chars(HEX, 8)}-${chars(HEX, 4)}-${chars(HEX, 4)}-${chars(HEX, 12)}"
        return item(id, show.id, show, "https://img.example.org/${chars(LOWER, 10)}/3000x3000.jpg", media)
    }

    private fun torrentFile(): PlayableItem {
        val media = "https://totum.home.test/fetch/torrent/${chars(HEX, 40)}/4?totumToken=${secrets[0]}&name=S01E04.mkv"
        return item("torrent:${chars(HEX, 40)}:4", "torrent:show", podcasts[0], "https://img.example.org/t.jpg", media)
    }

    private fun item(
        id: String,
        source: String,
        maker: BackupSubscription,
        picture: String,
        media: String? = null,
    ): PlayableItem = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId(source),
        title = title(),
        publishedAt = if (media == null) null else Instant.ofEpochMilli(NOW - random.nextLong(YEAR_MS)),
        publishedText = if (media == null) "${random.nextInt(1, 11)} months ago" else null,
        duration = random.nextInt(60, 9_000).seconds,
        author = maker.title,
        publisher = maker.publisher,
        thumbnailUrl = HttpUrl.of(picture),
        mediaUrl = media?.let(HttpUrl::of),
        viewsText = if (media == null) "${random.nextInt(1, 900)}K views" else null,
        sourceUrl = HttpUrl.of(maker.url),
    ).asPlayable()

    private fun anyItem(): PlayableItem = when (random.nextInt(20)) {
        in 0..12 -> video()
        in 13..18 -> episode()
        else -> torrentFile()
    }

    private val queue: List<QueueEntry> = List(size(6_900)) {
        val run = it / 7
        QueueEntry(
            anyItem(),
            if (run % 5 == 0) null else QueueGroup("group-$run", "Added together $run"),
            Instant.ofEpochMilli(NOW - it * MINUTE_MS),
        )
    }

    private fun queued(): PlayableItem = queue[random.nextInt(queue.size)].item

    private fun settings(): Map<String, String> = buildMap {
        repeat(150) { put("setting$it", if (it % 2 == 0) "true" else words(2)) }
        awkward.forEachIndexed { i, text -> put("awkward$i", text) }
        put("pins.v1", pinsJson())
        put("homeServerToken", secrets[0])
        put("a.refresh_token", "dropped by its name")
    }

    private fun pinsJson(): String = List(40) { """{"kind":"album","id":"${chars(ID, 16)}","title":"${words(3)}"}""" }
        .joinToString(",", "[", "]")

    private fun backup(): Backup = Backup(
        createdAtEpochMs = NOW,
        appVersion = "0.1.0-test",
        subscriptions = podcasts,
        playlists = List(12) { n ->
            BackupPlaylist(if (n == 0) STARRED else "${words(2)} $n", List(size(60)) { queued().toBackup() })
        },
        history = List(size(1_000)) { (if (oneIn(2)) queued() else anyItem()).toBackup() },
        progress = queue.filterIndexed { i, _ -> i % 2 == 0 }.map {
            val done = oneIn(3)
            val length = it.item.item.duration?.inWholeMilliseconds
            val reached = if (done) 0L else random.nextLong(1_000, 9_000_000)
            BackupProgress(it.item.item.id.value, reached, length, if (done) 1L else null)
        },
        settings = settings(),
        groups = List(10) { n -> BackupGroup("${words(1)} $n", List(size(50)) { channels.random(random) }) },
        cancelledDownloads = List(size(100)) { chars(ID, 11) },
    )

    private fun eventMessage(n: Int): String = when {
        n % 9 == 0 -> nextAwkward()
        n % 4 == 0 ->
            "route ${queued().item.id.value} -> https://rr1.googlevideo.com/videoplayback?expire=1&sig=${chars(ID, 40)}"
        n % 3 == 0 -> "now playing \"${queued().item.title}\" by ${words(2)} [handle=Video offline=true listen=false]"
        else -> "${words(20)} took ${random.nextInt(9_000)}ms, ${random.nextInt(99)} of ${random.nextInt(99)}"
    }

    public fun inputs(): AppStateInputs = AppStateInputs(
        backup = backup(),
        queue = QueueSnapshot(queue, currentIndex = 40),
        downloaded = List(size(800)) { n ->
            DownloadedMedia(
                queue[n * 2 % queue.size].item,
                "/data/files/$n.m4a",
                audioOnly = n % 3 != 0,
                downloadedAt = Instant.ofEpochMilli(NOW - n * HOUR_MS),
            )
        },
        records = List(size(100)) { n ->
            val state = if (n % 2 == 0) DownloadState.Downloading(50, 100) else DownloadState.Failed(nextAwkward())
            DownloadRecord(queue[(n * 2 + 1) % queue.size].item, state)
        },
        locked = queue.take(20).mapTo(mutableSetOf()) { it.item.item.id.value },
        listens = List(size(2_400)) { n ->
            val heard = queued().item
            ListenFact(
                atMs = NOW - n * HOUR_MS,
                title = heard.title,
                author = heard.author,
                source = heard.sourceId.value,
                album = null,
                kind = "video",
                watched = n % 2 == 0,
                heardMs = random.nextLong(9_000_000),
                durationMs = heard.duration?.inWholeMilliseconds,
                counted = n % 5 != 0,
                itemId = heard.id.value,
            )
        },
        stats = List(size(3_000)) { n ->
            StatFact(NOW - n * MINUTE_MS, "use:kind${n % 12}", """{"type":"use","detail":"${eventMessage(n)}"}""")
        },
        trail = List(size(60)) { queued() },
        trailCursor = 30,
        events = List(size(1_500)) { n ->
            Breadcrumbs.Entry(NOW - (1_500 - n) * 1_000L, TAGS[n % TAGS.size], eventMessage(n), n.toLong())
        },
        channels = channels,
        starredName = STARRED,
        appVersion = "0.1.0-test",
        nowMs = NOW,
        zone = ZoneId.of("Europe/London"),
        sizeOf = { path -> 1_000_000L + path.hashCode().and(0xFFFFF) },
        secrets = secrets,
        hosts = hosts,
        titleFor = { id, title, _ -> if (id.hashCode() % 20 == 0) "Something happened" else title },
    )

    public fun preferences(): Map<String, Map<String, Any?>> = mapOf(
        "totum_settings" to settings() + mapOf("gapless" to true, "height" to 1080, "speed" to 1.5f, "none" to null),
        "exsurge" to mapOf("state.v1" to """{"phase":"IDLE","authToken":"${secrets[0]}","note":"${words(9)}"}"""),
        "totum_pins" to mapOf("tags" to setOf("b", "a", awkward[0]), "pins" to pinsJson()),
        "totum_seen_bell" to List(size(3_000)) { "seen-$it" to chars(ID, 11) }.toMap(),
        "youtube_account" to mapOf("access" to "made-up-access-value-1", "expires" to 5L),
        "youtube_account_2" to mapOf("access" to "made-up-access-value-2"),
        "totum_diagnostics" to mapOf("install_id" to INSTALL_ID),
    )

    public companion object {
        public const val NOW: Long = 1_793_000_000_000L
        public const val INSTALL_ID: String = "123e4567-e89b-12d3-a456-426614174000"

        public fun textOf(gzipped: ByteArray): String =
            GZIPInputStream(ByteArrayInputStream(gzipped)).use { it.readBytes().toString(Charsets.UTF_8) }

        public fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

        private val KEY_IN_ADDRESS = Regex("""[?&](?:key|sig)=([A-Za-z0-9_-]{16,})""")
        private const val STARRED = "\u2B50 Starred"
        private const val MINUTE_MS = 60_000L
        private const val HOUR_MS = 3_600_000L
        private const val YEAR_MS = 31_536_000_000L
        private const val HEX = "0123456789abcdef"
        private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
        private const val ID = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        private val TAGS = listOf("queue", "player", "download", "home", "route", "diagnostics")
        private val WORDS = (
            "garden river history tennis final morning piano nocturne interview secret token cookie the of and with " +
                "episode market weather mountain election science coffee kitchen travel basics review live music " +
                "winter planet engine story letter window football railway island castle bread ocean theatre"
            ).split(" ")
    }
}
