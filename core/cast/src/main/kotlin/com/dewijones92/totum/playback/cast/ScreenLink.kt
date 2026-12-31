package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.playback.cast.control.CanPlay
import com.dewijones92.totum.playback.cast.control.CannotPlay
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

public data class ScreenReport(
    val positionMs: Long,
    val playing: Boolean,
    val buffering: Boolean,
    val ended: Boolean,
    val error: String?,
    val atMs: Long,
    val load: Long? = null,
    val volumePercent: Int? = null,
    val cannot: List<CannotPlay> = emptyList(),
)

public data class NowPlaying(
    val title: String,
    val by: String?,
    val playing: Boolean,
    val onScreen: String?,
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    val atMs: Long = 0L,
    val speed: Float = 1f,
)

public data class Screen(
    val id: String,
    val name: String,
    val seenAtMs: Long,
    val codecs: String = "",
    val height: Int? = null,
    val tab: String = "",
    val byeAtMs: Long = 0,
    val switchesPicture: Boolean = false,
    val canPlay: CanPlay? = null,
)

public enum class ScreenHost(public val word: String) {
    PHONE("phone"),
    PI("pi"),
}

@Suppress("TooManyFunctions")
public class ScreenLink(
    private val key: String?,
    private val page: () -> ByteArray,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pollWaitMs: Long = POLL_WAIT_MS,
    private val host: ScreenHost = ScreenHost.PHONE,
    private val queue: () -> ScreenQueue? = { null },
    private val guest: (String) -> String? = { null },
) {
    private val lock = ReentrantLock()
    private val arrived = lock.newCondition()
    private val screens = ConcurrentHashMap<String, Screen>()
    private val sent = mutableMapOf<String, MutableList<Pair<Long, String>>>()
    private val random = SecureRandom()
    private var numbered = 0L
    private val pictures = ScreenPictures(clock)

    /** For what the page says to a person: a tablet is called a tablet. [ScreenHost.word] is part of the protocol. */
    private val hostInWords: String get() = if (host == ScreenHost.PHONE) DeviceWord.word else host.word

    @Volatile
    public var onReport: (String, ScreenReport) -> Unit = { _, _ -> }

    @Volatile
    public var onScreensChanged: (List<Screen>) -> Unit = {}

    @Volatile
    public var onBye: (id: String, atMs: Long) -> Unit = { _, _ -> }

    /** A screen that never said goodbye came anew: what the one before it played is not playing any more. */
    @Volatile
    public var onNewTab: (id: String) -> Unit = {}

    @Volatile
    public var onWatch: (String) -> Unit = {}

    @Volatile
    public var onSeek: (String, Long) -> Unit = { _, _ -> }

    @Volatile
    public var onDisconnect: (String) -> Unit = {}

    @Volatile
    public var onCommand: ((String, ScreenTransportCommand) -> Unit)? = null

    @Volatile
    public var nowPlaying: NowPlaying? = null

    private val commandsTaken = AtomicLong()

    public fun present(): List<Screen> = screens.values.filter {
        clock() - it.seenAtMs < GONE_AFTER_MS
    }.sortedBy { it.name }

    public fun screen(id: String): Screen? = screens[id]

    public fun evictGone(afterMs: Long): List<String> = lock.withLock {
        val gone = screens.values.filter { clock() - it.seenAtMs >= afterMs }.map { it.id }
        drop(gone)
        if (gone.isNotEmpty()) Diag.log(TAG, "screens not heard from for ${afterMs / MS_PER_S}s forgotten: $gone")
        gone
    }

    /** As if it had never said hello. */
    public fun forget(screenId: String): Unit = lock.withLock { drop(listOf(screenId)) }

    private fun drop(ids: List<String>) {
        ids.forEach { id ->
            screens.remove(id)
            sent.remove(id)
        }
        pictures.forget(ids)
    }

    public fun heardWithin(id: String, ms: Long): Boolean =
        screens[id]?.let { it.byeAtMs == 0L && clock() - it.seenAtMs < ms } == true

    public fun send(screenId: String, command: String): Long = lock.withLock {
        val number = ++numbered
        val queue = sent.getOrPut(screenId) { mutableListOf() }
        queue += number to command
        while (queue.size > KEPT_COMMANDS) queue.removeAt(0)
        arrived.signalAll()
        Diag.log(TAG, "screen $screenId <- #$number ${command.withoutQueries()}")
        number
    }

    private val relayPrefix: String? = key?.let(ScreenAddress::prefixFor)
    private val relayedCalls = AtomicLong()
    private val refusedCalls = AtomicLong()

    private fun countRelayed(isPage: Boolean, path: String, from: String) {
        val calls = relayedCalls.incrementAndGet()
        if (!isPage && calls != 1L && calls % RELAYED_LOG_EVERY != 0L) return
        Diag.log(
            TAG,
            "dewidebug $from reached the screen through the home server's relay session path: " +
                "${if (isPage) "the page" else path} (calls that came this way so far: $calls)",
        )
    }

    private fun withoutRelayPrefix(path: String): String {
        val prefix = relayPrefix ?: return path
        val rest = path.removePrefix(prefix)
        return if (rest.length < path.length && (rest.startsWith('/') || rest.startsWith('?'))) rest else path
    }

    private fun pathOf(local: String): String = local.substringBefore('?').trimEnd('/')

    private fun isPage(path: String): Boolean = path == "/screen" || (key == null && path.isEmpty())

    /** Whether this is the page's address or one of the calls it makes. */
    public fun owns(address: String): Boolean =
        pathOf(withoutRelayPrefix(address)).let { isPage(it) || it.startsWith("/screen/") }

    public fun replyTo(request: HttpRequest): HttpReply? {
        if (!owns(request.path)) return null
        val local = withoutRelayPrefix(request.path)
        val relayed = local.length < request.path.length
        val path = pathOf(local)
        val pagePath = isPage(path)
        if (relayed) countRelayed(pagePath, path, request.from)
        if (pagePath) return HttpReply.Bytes(Http.OK, "text/html; charset=utf-8", pageForHost(), NO_CACHE)
        val query = queryOf(local)
        if (key != null && query["key"] != key) {
            query["key"]?.let(guest)?.let { return guestCall(it, path, query, request.from) }
            Diag.warn(TAG, "${request.from} asked for $path with the wrong key; refused")
            return json(Http.CLIENT_ERROR, """{"error":"$SCREEN_WRONG_KEY"}""")
        }
        if (key == null && !ScreenCaller.isThePage(request)) return notThePage(request, path)
        return call(path, query, request.from)
    }

    /** For a caller whose id was proved before it came here. What it says of its own id or key counts for nothing. */
    public fun replyToGuest(screenId: String, call: String, says: String, from: String): HttpReply {
        val query = runCatching { queryOf("?$says") }.getOrNull()
        if (query == null) {
            Diag.warn(TAG, "dewidebug $from said something unreadable with $call; refused")
            return json(Http.CLIENT_ERROR, """{"error":"unreadable"}""")
        }
        return guestCall(screenId, "/screen/$call", query - "key" + ("id" to screenId), from)
    }

    private fun guestCall(screenId: String, path: String, query: Map<String, String>, from: String): HttpReply {
        val mayCall = path in GUEST_CALLS && query["action"] != "row"
        if (query["id"] == screenId && mayCall) return call(path, query, from)
        Diag.warn(TAG, "dewidebug $from asked for $path as ${query["id"]} with the key of $screenId; refused")
        return json(Http.FORBIDDEN, """{"error":"not for this screen"}""")
    }

    private fun notThePage(request: HttpRequest, path: String): HttpReply {
        val count = refusedCalls.incrementAndGet()
        if (count == 1L || count % RELAYED_LOG_EVERY == 0L) {
            Diag.warn(
                TAG,
                "dewidebug ${request.from} asked for $path, but not from the page served here " +
                    "(origin=${request.header("origin")?.take(NAME_CHARS)}); refused (so far: $count)",
            )
        }
        return json(Http.FORBIDDEN, """{"error":"🔄 reload this page to go on"}""")
    }

    private fun call(path: String, query: Map<String, String>, from: String): HttpReply = when (path) {
        "/screen/hello" -> hello(query, from)
        "/screen/poll" -> poll(query)
        "/screen/state" -> state(query)
        "/screen/watch" -> watch(query, from)
        "/screen/seek" -> command(query + ("action" to "seek") + ("here" to "1"), from)
        "/screen/do" -> command(query, from)
        "/screen/queue" -> queuePage(query, from)
        "/screen/bye" -> bye(query, from)
        else -> json(Http.NOT_FOUND, """{"error":"no such call"}""")
    }

    private fun hello(query: Map<String, String>, from: String): HttpReply {
        val id = query["id"]?.takeIf { it.isNotBlank() }?.take(ID_CHARS) ?: newId()
        val tab = query["tab"].orEmpty().take(TAB_CHARS)
        val name = query["name"]?.take(NAME_CHARS)?.ifBlank { null } ?: "PC (browser)"
        val before = screens[id]
        if (before == null && !roomForAnother()) {
            Diag.warn(TAG, "$from said hello as $id, but $MAX_SCREENS screens are already here; refused")
            return json(Http.CLIENT_ERROR, """{"error":"too many screens"}""")
        }
        val codecs = query["codecs"].orEmpty()
        val height = query["height"]?.toDoubleOrNull()?.toInt()
        val after = lock.withLock { sent[id]?.lastOrNull()?.first ?: 0L }
        screens[id] = Screen(
            id = id,
            name = name,
            seenAtMs = clock(),
            codecs = codecs,
            height = height,
            tab = tab,
            switchesPicture = query["switches"] == "1",
            canPlay = CanPlay.read(query["plays"]),
        )
        noteHello(before, screens.getValue(id), from)
        if (before == null || before.name != name || before.byeAtMs != 0L) onScreensChanged(present())
        val can = """{"queue":${queue() != null},"control":${onCommand != null}}"""
        return json(
            Http.OK,
            """{"id":${quoted(id)},"after":$after,"host":${quoted(host.word)},"can":$can,""" +
                """"now":${nowJson(nowPlaying, id)}}""",
        )
    }

    private fun noteHello(before: Screen?, now: Screen, from: String) {
        if (before != null && now.tab.isNotEmpty() && before.tab != now.tab) {
            val older = before.tab.ifEmpty { "an unnumbered tab" }
            Diag.log(TAG, "screen ${now.id}: a newer tab (${now.tab}) took over from $older")
            lock.withLock { arrived.signalAll() }
            if (before.byeAtMs == 0L) onNewTab(now.id)
        }
        when {
            before == null -> Diag.log(
                TAG,
                "screen \"${now.name}\" (${now.id}) from $from said hello to the ${host.word} " +
                    "[codecs=${now.codecs} height=${now.height} switches=${now.switchesPicture}]",
            )
            before.byeAtMs != 0L -> Diag.log(TAG, "screen ${now.id} said hello again after saying goodbye")
            before.name != now.name ->
                Diag.log(TAG, "screen ${now.id} is now called \"${now.name}\" (was \"${before.name}\")")
        }
    }

    private fun poll(query: Map<String, String>): HttpReply {
        val id = query["id"] ?: return json(Http.CLIENT_ERROR, """{"error":"no id"}""")
        val after = query["after"]?.toLongOrNull() ?: 0L
        val known = screens[id]
        if (known == null || known.byeAtMs != 0L) {
            Diag.log(
                TAG,
                "poll from $id, which ${if (known == null) "is not known" else "said goodbye"}; told to say hello"
            )
            return json(Http.CLIENT_ERROR, """{"error":"say hello first"}""")
        }
        if (replacedBy(id, query)) return replaced(id, "poll")
        touch(id)
        val waitUntil = clock() + pollWaitMs
        val due = lock.withLock {
            var waiting = pending(id, after)
            while (waiting.isEmpty() && clock() < waitUntil && !replacedBy(id, query)) {
                arrived.await((waitUntil - clock()).coerceAtLeast(1), TimeUnit.MILLISECONDS)
                waiting = pending(id, after)
            }
            waiting
        }
        if (replacedBy(id, query)) return replaced(id, "poll")
        return json(Http.OK, due.joinToString(",", "[", "]") { (n, command) -> """{"n":$n,"command":$command}""" })
    }

    private fun pending(id: String, after: Long) = sent[id].orEmpty().filter { it.first > after }

    private fun state(query: Map<String, String>): HttpReply {
        val id = query["id"] ?: return json(Http.CLIENT_ERROR, """{"error":"no id"}""")
        if (replacedBy(id, query)) return replaced(id, "state")
        touch(id)
        val report = ScreenReport(
            positionMs = query["pos"]?.toLongOrNull() ?: 0L,
            playing = query["playing"] == "1",
            buffering = query["buffering"] == "1",
            ended = query["ended"] == "1",
            error = query["error"]?.ifBlank { null },
            atMs = clock(),
            load = query["load"]?.toLongOrNull(),
            volumePercent = query["vol"]?.toIntOrNull()?.coerceIn(0, MAX_PERCENT),
            cannot = CannotPlay.read(query["cannot"]),
        )
        report.error?.let { Diag.warn(TAG, "screen $id reports an error: $it") }
        onReport(id, report)
        pictures.heard(id, query)?.let { send(id, it) }
        val queue = queue()
        val coming = queue?.nextIsComing() == true
        val version = queue?.version() ?: "null"
        return json(Http.OK, """{"now":${nowJson(nowPlaying, id)},"coming":$coming,"queue":$version}""")
    }

    private fun watch(query: Map<String, String>, from: String): HttpReply {
        val id = query["id"] ?: return json(Http.CLIENT_ERROR, """{"error":"no id"}""")
        val screen = screens[id]
        if (screen == null) {
            Diag.warn(TAG, "Watch here from $from for screen $id, which has not said hello; refused")
            return json(Http.NOT_FOUND, """{"error":"say hello first"}""")
        }
        if (replacedBy(id, query)) return replaced(id, "watch")
        touch(id)
        Diag.log(
            TAG,
            "Watch here pressed on \"${screen.name}\" ($id) from $from; now=${nowPlaying ?: "nothing on the phone"}"
        )
        onWatch(id)
        return json(Http.OK, """{"asked":true}""")
    }

    private fun command(query: Map<String, String>, from: String): HttpReply {
        val id = query["id"] ?: return json(Http.CLIENT_ERROR, """{"error":"no id"}""")
        val command = when (val read = readScreenCommand(query)) {
            is ScreenCommandRead.Refused -> {
                Diag.warn(TAG, "a command from $from for screen $id refused: ${read.why} (action=${query["action"]})")
                return json(Http.CLIENT_ERROR, refusalJson(read.why))
            }
            is ScreenCommandRead.Understood -> read.command
        }
        val screen = screens[id]
        if (screen == null) {
            Diag.warn(
                TAG,
                "${command.words}: from $from for screen $id, which has not said hello; ignored, answered as any other",
            )
            return json(Http.OK, ASKED)
        }
        if (screen.byeAtMs != 0L) {
            Diag.warn(TAG, "dewidebug ${command.words}: from $from for screen $id, which said goodbye; refused")
            return json(Http.CLIENT_ERROR, refusalJson(SAY_HELLO))
        }
        if (replacedBy(id, query)) return replaced(id, "a command")
        touch(id)
        val who = "the PC screen page \"${screen.name}\" ($id) from $from"
        val refusal = perform(id, command)
        if (refusal != null) {
            Diag.warn(TAG, "dewidebug ${command.words}, asked by $who: refused, $refusal")
            val queueSaidNo = command is ScreenCommand.PlayRow && queue() != null
            return json(if (queueSaidNo) Http.NOT_FOUND else Http.CLIENT_ERROR, refusalJson(refusal))
        }
        val taken = commandsTaken.incrementAndGet()
        Diag.log(TAG, "dewidebug ${command.words}, asked by $who: handed to the ${host.word} (command #$taken here)")
        if (command !is ScreenCommand.SeekInVideo) {
            FirstUses.note(
                FirstUses.Feature.SCREEN_PAGE_COMMAND,
                "${command.words} from $who",
                "handed to the ${host.word}",
            )
        }
        return json(Http.OK, ASKED)
    }

    private fun perform(id: String, command: ScreenCommand): String? = when (command) {
        is ScreenCommand.SeekInVideo -> {
            onSeek(id, command.positionMs)
            null
        }
        is ScreenCommand.PlayRow -> queue()?.play(command.position, command.key) ?: noQueueIfMissing()
        ScreenCommand.Disconnect -> {
            onDisconnect(id)
            null
        }
        is ScreenTransportCommand -> transport(id, command)
    }

    private fun transport(id: String, command: ScreenTransportCommand): String? {
        val source = queue()
        if (command == ScreenTransportCommand.PlayPause && nowPlaying == null && source != null) {
            Diag.log(
                TAG,
                "dewidebug play from the PC screen page ($id) with nothing loaded on the ${host.word}: " +
                    "the queue is asked to start its current item, as a TV connecting with nothing loaded does",
            )
            return source.startCurrent()
        }
        val run = onCommand ?: return "no play controls on the $hostInWords yet"
        run(id, command)
        return null
    }

    private fun noQueueIfMissing(): String? = NO_QUEUE.takeIf { queue() == null }

    private fun refusalJson(why: String) = """{"error":${quoted("⚠️ " + why)}}"""

    private fun nowJson(now: NowPlaying?, id: String): String {
        if (now == null) return "null"
        val moved = if (now.playing) ((clock() - now.atMs).coerceAtLeast(0) * now.speed).toLong() else 0L
        val position = now.positionMs?.let { at -> (at + moved).let { p -> now.durationMs?.let(p::coerceAtMost) ?: p } }
        return """{"title":${quoted(now.title)},"by":${now.by?.let(::quoted) ?: "null"},""" +
            """"playing":${now.playing},"here":${now.onScreen == id},""" +
            """"pos":${position ?: "null"},"dur":${now.durationMs ?: "null"}}"""
    }

    private fun queuePage(query: Map<String, String>, from: String): HttpReply {
        val id = query["id"] ?: return json(Http.CLIENT_ERROR, """{"error":"no id"}""")
        val start = query["from"]?.let { it.toIntOrNull()?.takeIf { at -> at >= 0 } ?: -1 }
        val count = query["count"]?.toIntOrNull()?.coerceIn(1, MAX_QUEUE_ROWS) ?: QUEUE_ROWS
        val source = queue()
        val refusal = queueRefusal(start, id) ?: NO_QUEUE.takeIf { source == null }
        if (refusal != null || source == null) {
            Diag.warn(TAG, "dewidebug queue rows for screen $id from $from refused: $refusal (from=${query["from"]})")
            return json(Http.CLIENT_ERROR, refusalJson(refusal ?: NO_QUEUE))
        }
        if (replacedBy(id, query)) return replaced(id, "queue")
        touch(id)
        val page = source.page(start, count)
        Diag.log(
            TAG,
            "dewidebug queue rows for \"${screens[id]?.name}\" ($id) from $from: " +
                "asked from=${start ?: "around the current"} count=$count; " +
                "sent #${page.from}..#${page.from + page.rows.size - 1} of ${page.total} " +
                "(current=${page.current ?: "none"}, version=${page.version})",
        )
        return json(Http.OK, queuePageJson(page))
    }

    private fun queueRefusal(start: Int?, id: String): String? {
        val screen = screens[id]
        return when {
            start == -1 -> "no usable from"
            screen == null || screen.byeAtMs != 0L -> SAY_HELLO
            else -> null
        }
    }

    private fun bye(query: Map<String, String>, from: String): HttpReply {
        val id = query["id"] ?: return json(Http.CLIENT_ERROR, """{"error":"no id"}""")
        val screen = screens[id]
        when {
            screen == null -> Diag.log(TAG, "goodbye from $from for $id, which is not known; ignored")
            replacedBy(id, query) ->
                Diag.log(TAG, "goodbye from a replaced tab of $id ($from); the newer tab stays")
            else -> {
                val atMs = clock()
                screens[id] = screen.copy(byeAtMs = atMs)
                Diag.log(TAG, "screen \"${screen.name}\" ($id) from $from said goodbye; its page was closed")
                onBye(id, atMs)
            }
        }
        return json(Http.OK, """{"bye":true}""")
    }

    private fun replacedBy(id: String, query: Map<String, String>): Boolean {
        val said = query["tab"].orEmpty()
        val current = screens[id]?.tab ?: return false
        return said.isNotEmpty() && current != said
    }

    private fun replaced(id: String, call: String): HttpReply {
        Diag.log(TAG, "$call from an older tab of $id; told it was replaced")
        return json(Http.CONFLICT, """{"replaced":true}""")
    }

    private fun newId(): String {
        val bytes = ByteArray(ID_BYTES).also(random::nextBytes)
        return "screen-" + bytes.joinToString("") { "%02x".format(it) }
    }

    private fun roomForAnother(): Boolean {
        if (screens.size < MAX_SCREENS) return true
        screens.values.removeAll { clock() - it.seenAtMs >= GONE_AFTER_MS }
        return screens.size < MAX_SCREENS
    }

    private fun pageForHost(): ByteArray {
        val asWritten = String(page(), Charsets.UTF_8)
        return when (host) {
            ScreenHost.PHONE -> asWritten.replace(DEVICE_MARKER, "data-device=\"${DeviceWord.word}\"")
            ScreenHost.PI -> asWritten.replace(HOST_MARKER, "data-host=\"${host.word}\"")
        }.toByteArray()
    }

    private fun touch(id: String) {
        screens.computeIfPresent(id) { _, screen -> screen.copy(seenAtMs = clock()) }
    }

    private fun json(status: Int, body: String) =
        HttpReply.Bytes(status, "application/json", body.toByteArray(), NO_CACHE)

    private companion object {
        const val TAG = "screen"
        const val POLL_WAIT_MS = 20_000L
        const val GONE_AFTER_MS = 60_000L
        const val KEPT_COMMANDS = 50
        const val NAME_CHARS = 40
        const val ID_CHARS = 64
        const val TAB_CHARS = 40
        const val ID_BYTES = 16
        const val MAX_PERCENT = 100
        const val MS_PER_S = 1_000L
        const val MAX_SCREENS = 32
        const val RELAYED_LOG_EVERY = 500L
        const val HOST_MARKER = "data-host=\"phone\""
        const val DEVICE_MARKER = "data-device=\"phone\""
        const val QUEUE_ROWS = 40
        const val MAX_QUEUE_ROWS = 100
        const val ASKED = """{"asked":true}"""
        const val NO_QUEUE = "no queue to show on this host yet"
        const val SAY_HELLO = "say hello first"
        val GUEST_CALLS = setOf("/screen/hello", "/screen/poll", "/screen/state", "/screen/do", "/screen/bye")
        val NO_CACHE = mapOf("Cache-Control" to "no-store")
    }
}

internal const val SCREEN_WRONG_KEY = "wrong key"

private val URL_QUERY = Regex("""(https?://[^"?\s]*)\?[^"\s]*""")

private fun String.withoutQueries(): String = replace(URL_QUERY) { "${it.groupValues[1]}?…" }

public data class ScreenLoad(
    val load: Long,
    val stream: RoutedStream,
    val positionMs: Long,
    val play: Boolean,
    val rate: Float,
    val title: String,
    val subs: String?,
    val playWhatYouCan: Boolean = false,
)

public fun loadCommand(it: ScreenLoad): String =
    """{"do":"load","load":${it.load},"url":${quoted(it.stream.url)},"pos":${it.positionMs},"play":${it.play},""" +
        """"rate":${it.rate},"title":${quoted(it.title)},"subs":${it.subs?.let(::quoted)}""" +
        """${if (it.stream.direct) ""","direct":true""" else ""}""" +
        """${if (it.playWhatYouCan) ""","anyway":true""" else ""}}"""

public fun showPictureCommand(url: String, title: String, direct: Boolean = false): String =
    """{"do":"show","url":${quoted(url)},"title":${quoted(title)}${if (direct) ""","direct":true""" else ""}}"""

public fun quoted(text: String): String = buildString {
    append('"')
    text.forEach { c ->
        when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
        }
    }
    append('"')
}

internal fun queryOf(path: String): Map<String, String> =
    path.substringAfter('?', "").split('&').filter { '=' in it }.associate {
        URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
    }

public fun screenProfile(screen: Screen?): CastScreen {
    val reported = screen?.codecs.orEmpty().split('+').mapNotNull { token ->
        val family = VideoCodecFamily.entries.firstOrNull { it.name == token.substringBefore(':') }
        family?.let { it to token.substringAfter(':', "").toIntOrNull() }
    }
    val families = reported.map { it.first }.toSet().ifEmpty { setOf(VideoCodecFamily.AVC) }
    val height = (screen?.height ?: DEFAULT_SCREEN_HEIGHT).coerceIn(MIN_SCREEN_HEIGHT, MAX_SCREEN_HEIGHT)
    val perCodec = reported.mapNotNull { (family, cap) -> cap?.let { family to it } }.toMap()
    return CastScreen(screen?.name ?: "a PC", families, height, known = false, codecHeights = perCodec)
        .copy(switchesPicture = screen?.switchesPicture == true)
}

private const val DEFAULT_SCREEN_HEIGHT = 1080
private const val MIN_SCREEN_HEIGHT = 480
private const val MAX_SCREEN_HEIGHT = 2160

public fun reportIsCurrent(reportLoad: Long?, currentLoad: Long): Boolean =
    reportLoad == null || reportLoad >= currentLoad
