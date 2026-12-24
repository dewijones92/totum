package com.dewijones92.totum.data.torrent

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.network.await
import com.dewijones92.totum.data.torrent.HttpHomeTorrentServer.Companion.HTTP_GATEWAY_TIMEOUT
import com.dewijones92.totum.data.torrent.HttpHomeTorrentServer.Companion.HTTP_UNAUTHORIZED
import com.dewijones92.totum.data.torrent.HttpHomeTorrentServer.Companion.TOKEN_HEADER
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.last
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.TimeSource

internal class ProwlarrSearch(
    private val client: OkHttpClient,
    private val prowlarrBase: String,
    private val prowlarrApiKey: () -> String,
    private val token: () -> String,
    private val lateDeadlineMs: Long,
    private val clock: () -> Long = System::currentTimeMillis,
    private val alsoAsk: List<NamedSearch> = emptyList(),
) {
    @Volatile
    private var warmedAtMs: Long? = null
    private val warming = AtomicBoolean(false)

    suspend fun warm() {
        val now = clock()
        val last = warmedAtMs
        if (last != null && now - last < WARM_EVERY_MS) {
            Diag.log("torrent", "search opened: indexers warmed ${(now - last) / MS_PER_S}s ago, not again")
            return
        }
        if (!warming.compareAndSet(false, true)) {
            Diag.log("torrent", "search opened: a warm is already running, not a second")
            return
        }
        try {
            warmProxied(now)
        } finally {
            warming.set(false)
        }
    }

    private suspend fun warmProxied(now: Long) {
        val proxied = (indexers ?: listIndexers()?.also { indexers = it }).orEmpty().filter { it.proxied }
        if (proxied.isEmpty()) {
            Diag.log("torrent", "search opened: no indexer goes through FlareSolverr, nothing to warm")
            return
        }
        proxied.forEach { indexer ->
            val started = TimeSource.Monotonic.markNow()
            val answer = searchOne(WARM_QUERY, indexer)
            if (answer is TorrentSearchResult.Success) warmedAtMs = now
            Diag.log(
                "torrent",
                "search opened: warmed ${indexer.name} in ${started.elapsedNow().inWholeMilliseconds}ms so its " +
                    "Cloudflare clearance is ready " +
                    "(${if (answer is TorrentSearchResult.Success) "answered" else "failed"})",
            )
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    private val fanOut = SearchFanOut(lateDeadlineMs)

    @Volatile
    private var indexers: List<Indexer>? = null

    suspend fun search(query: String, category: TorrentCategory = TorrentCategory.ANY): TorrentSearchResult =
        updates(query, category).last()

    fun updates(
        query: String,
        category: TorrentCategory = TorrentCategory.ANY,
        also: List<NamedSearch> = alsoAsk,
    ): Flow<TorrentSearchResult> = fanOut.updates(
        query,
        listed = indexers?.let { homeSources(it, category) },
        listing = { homeSources(listIndexers()?.also { indexers = it }, category) },
        alsoAsk = also,
    )

    private companion object Wording {
        const val NONE_LIST_IT = "every indexer, since none lists the category,"
    }

    private fun homeSources(listed: List<Indexer>?, category: TorrentCategory): List<NamedSearch> {
        val carrying = listed?.filter { category.newznab == null || category.newznab in it.categories }
        if (listed != null && category != TorrentCategory.ANY) {
            Diag.log(
                "torrent",
                "${category.name.lowercase()} search asks " +
                    "${carrying?.joinToString { it.name }?.ifEmpty { NONE_LIST_IT }} " +
                    "(${listed.size - carrying.orEmpty().size} indexer(s) carry no ${category.newznab})",
            )
        }
        return if (carrying.isNullOrEmpty()) {
            listOf(NamedSearch(ALL_INDEXERS) { searchOne(it, null, category) })
        } else {
            carrying.map { indexer -> NamedSearch(indexer.name) { searchOne(it, indexer, category) } }
        }
    }

    private suspend fun listIndexers(): List<Indexer>? {
        val request = Request.Builder()
            .url("$prowlarrBase/api/v1/indexer")
            .header("X-Api-Key", prowlarrApiKey())
            .header(TOKEN_HEADER, token())
            .build()
        val listed = try {
            client.newCall(request).await().use { response ->
                if (!response.isSuccessful) null else parseIndexers(response.body.string())
            }
        } catch (e: IOException) {
            Diag.warn("torrent", "could not list the home server's indexers; searching them all at once", e)
            null
        }
        Diag.log(
            "torrent",
            "indexers: ${listed?.joinToString { "${it.id} ${it.name}" } ?: "unknown, searching them all at once"}"
        )
        return listed
    }

    private fun parseIndexers(body: String): List<Indexer>? =
        (runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonArray)?.mapNotNull { element ->
            val indexer = element as? JsonObject ?: return@mapNotNull null
            val enabled = indexer["enable"]?.jsonPrimitive?.booleanOrNull ?: true
            val id = indexer["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val proxied = (indexer["tags"] as? JsonArray)?.isNotEmpty() == true
            val name = indexer["name"]?.jsonPrimitive?.contentOrNull ?: "indexer $id"
            Indexer(id, name, proxied, categoriesOf(indexer)).takeIf { enabled }
        }

    private val restingUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun resting(name: String): Boolean = (restingUntil[name] ?: 0L) > clock()

    private fun paused(label: String, said: String): TorrentSearchResult {
        val known = restingUntil.put(label, clock() + REST_MS)
        if (known == null || known <= clock()) {
            Diag.warn(
                "torrent",
                "$label is paused by Prowlarr after errors (\"${said.take(LOGGED_BODY)}\"); its results are left " +
                    "out and it is not asked again for ${REST_MS / MS_PER_S / SECONDS_A_MINUTE} minutes",
            )
        }
        return TorrentSearchResult.Success(emptyList())
    }

    private suspend fun searchOne(
        query: String,
        indexer: Indexer?,
        category: TorrentCategory = TorrentCategory.ANY,
    ): TorrentSearchResult {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8)
        val only = indexer?.let { "&indexerIds=${it.id}" }.orEmpty()
        val ofCategory = category.newznab?.let { "&categories=$it" }.orEmpty()
        val request = Request.Builder()
            .url("$prowlarrBase/api/v1/search?query=$encoded&type=search$ofCategory$only")
            .header("X-Api-Key", prowlarrApiKey())
            .header(TOKEN_HEADER, token())
            .build()
        val label = indexer?.name ?: "all indexers"
        if (indexer != null && resting(indexer.name)) return TorrentSearchResult.Success(emptyList())
        return try {
            client.newCall(request).await().use { response -> read(response, query, label) }
        } catch (e: IOException) {
            // The Pi is only reachable at home or over wg-home, so this is the ordinary case of
            // being elsewhere rather than a fault. Said plainly so the UI can say it plainly.
            Diag.warn("torrent", "search (${query.length} characters) ($label) could not reach the home server", e)
            TorrentSearchResult.Failure(e.message ?: "could not reach the home server")
        }
    }

    suspend fun magnetOf(link: TorrentLink.ViaIndexer): String? {
        val started = TimeSource.Monotonic.markNow()
        val request = Request.Builder()
            .url("$prowlarrBase${link.path}")
            .header("X-Api-Key", prowlarrApiKey())
            .header(TOKEN_HEADER, token())
            .build()
        val answer = try {
            noRedirects.newCall(request).await().use { response ->
                response.header("Location")?.takeIf { it.startsWith("magnet:", ignoreCase = true) }
                    ?: null.also {
                        Diag.warn(
                            "torrent",
                            "indexer link ${link.path.substringBefore('?')} answered HTTP ${response.code} " +
                                "(${response.header("Content-Type")}) with no magnet",
                        )
                    }
            }
        } catch (e: IOException) {
            Diag.warn("torrent", "indexer link ${link.path.substringBefore('?')} could not be reached", e)
            null
        }
        Diag.log(
            "torrent",
            "indexer link ${link.path.substringBefore('?')} -> " +
                "${if (answer != null) "a magnet" else "no magnet"} in ${started.elapsedNow().inWholeMilliseconds}ms",
        )
        return answer
    }

    private val noRedirects by lazy { client.newBuilder().followRedirects(false).build() }

    private fun read(response: Response, query: String, label: String): TorrentSearchResult {
        if (response.code == HTTP_BAD_REQUEST) {
            val text = response.body.string()
            if (PAUSED.containsMatchIn(text)) return paused(label, text)
            Diag.warn(
                "torrent",
                "search (${query.length} characters) ($label) failed: HTTP 400 — ${text.take(LOGGED_BODY)}",
            )
            return TorrentSearchResult.Failure("the home server answered HTTP 400")
        }
        if (!response.isSuccessful) {
            // Each code says something different to the person holding the phone, and
            // "HTTP 401" says nothing at all. A rejected token means the sign-in has to
            // be done again; a gateway timeout means the search itself was slow and
            // retrying may work; anything else is genuinely the server.
            val detail = when (response.code) {
                HTTP_UNAUTHORIZED -> "the home server rejected the sign-in — sign in again"
                HTTP_GATEWAY_TIMEOUT -> "the search took too long — try a narrower one"
                else -> "the home server answered HTTP ${response.code}"
            }
            Diag.warn("torrent", "search (${query.length} characters) ($label) failed: HTTP ${response.code} — $detail")
            return TorrentSearchResult.Failure(detail, slow = response.code == HTTP_GATEWAY_TIMEOUT)
        }
        val body = response.body.string()
        val results = parseProwlarr(body) ?: run {
            // A 200 that is not a search response means the request reached the wrong
            // thing — both services answer an unknown path with their own web UI rather
            // than a 404. Named precisely, because "0 results" and "you are talking to a
            // login page" look identical from the outside and have nothing in common.
            Diag.warn(
                "torrent",
                "search (${query.length} characters) ($label) got HTTP 200 but not a search response " +
                    "(${response.header("Content-Type")}, ${body.length} chars) — misrouted?",
            )
            return TorrentSearchResult.Failure("the home server returned an unreadable reply")
        }
        return TorrentSearchResult.Success(results)
    }
}

private fun categoriesOf(indexer: JsonObject): Set<Int> {
    val listed = (indexer["capabilities"] as? JsonObject)?.get("categories") as? JsonArray ?: return emptySet()
    return listed.flatMap { category ->
        val top = category as? JsonObject ?: return@flatMap emptyList()
        val subs = (top["subCategories"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        (listOf(top) + subs).mapNotNull { it["id"]?.jsonPrimitive?.intOrNull }
    }.toSet()
}

private data class Indexer(
    val id: Int,
    val name: String,
    val proxied: Boolean = false,
    val categories: Set<Int> = emptySet(),
)

private const val HTTP_BAD_REQUEST = 400
private const val LOGGED_BODY = 160
private const val SECONDS_A_MINUTE = 60L
private const val REST_MS = 10 * 60_000L
private val PAUSED = Regex("""(?i)indexers? (being|is|are) unavailable""")
private const val WARM_EVERY_MS = 10 * 60_000L
private const val WARM_QUERY = "ubuntu"
private const val MS_PER_S = 1_000L
private const val ALL_INDEXERS = "all indexers"
