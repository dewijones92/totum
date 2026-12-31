package com.dewijones92.totum.data.torrent

import com.dewijones92.totum.data.search.SearchHit
import com.dewijones92.totum.data.search.SearchOutcome
import com.dewijones92.totum.data.search.SearchQuery
import com.dewijones92.totum.data.search.SearchSection
import com.dewijones92.totum.data.search.TorrentSearchSource
import com.dewijones92.totum.data.search.WAITING_MORE_RESULTS
import com.dewijones92.totum.data.search.asSection
import com.dewijones92.totum.data.torrent.fake.FakeHomeTorrentServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Torrents arriving through the same seam as podcasts and videos.
 *
 * The point of this class is that the feature reaches the UI as one more `SearchHit` — so what
 * is worth testing is the ordering and the subtitle, because with twenty copies of one film
 * those two things ARE the user's decision.
 */
class TorrentSearchSourceTest {

    private val server = FakeHomeTorrentServer()
    private val source = TorrentSearchSource(server)

    private fun result(title: String, seeders: Int, size: Long = 1_000_000_000) =
        TorrentResult(title, TorrentLink.Magnet("magnet:?xt=urn:btih:$title"), seeders, size, indexer = "TPB")

    @Test
    fun `an audiobook source asks for audiobooks and its results say so`() = runTest {
        server.results = listOf(result("Dorn - Frida Halvard [M4B]", 1))
        val books = TorrentSearchSource(server, category = TorrentCategory.AUDIOBOOKS)

        val hits = (books.search(SearchQuery("dorn"), limit = 10, after = null) as SearchOutcome.Success)
            .page.items.filterIsInstance<SearchHit.Torrent>()

        assertEquals(listOf(TorrentCategory.AUDIOBOOKS), server.searchedCategories)
        assertEquals(listOf(TorrentCategory.AUDIOBOOKS), hits.map { it.category })
    }

    @Test
    fun `a slow home server reaches the section as slow, not as unreachable`() = runTest {
        server.failure = "the home server's indexers are slow to answer"
        server.slow = true

        val section = source.search(SearchQuery("x"), limit = 10, after = null).asSection { it.page.items }

        assertTrue((section as SearchSection.Failed).slow)
    }

    @Test
    fun `a flagged result is marked and listed after the others, even with more seeders`() = runTest {
        server.results = listOf(result("Some Film 2026 HDCAM", 500), result("Some Film 2026 1080p", 40))

        val hits = (source.search(SearchQuery("x"), limit = 10, after = null) as SearchOutcome.Success)
            .page.items.filterIsInstance<SearchHit.Torrent>()

        assertEquals(listOf("Some Film 2026 1080p", "Some Film 2026 HDCAM"), hits.map { it.title })
        assertEquals(listOf(false, true), hits.map { it.flagged })
        assertTrue(hits.last().trust.first(), hits.last().trust.first().startsWith("⚠️ Looks like a cinema recording"))
        assertTrue(hits.first().trust.any { it.startsWith("❔") })
    }

    @Test
    fun `flagged results go down before the cap, so they cannot crowd out the rest`() = runTest {
        server.results = (1..3).map { result("Copy $it CAM", 100 + it) } + result("The real one", 5)

        val hits = (source.search(SearchQuery("x"), limit = 2, after = null) as SearchOutcome.Success).page.items

        assertEquals("The real one", hits.first().title)
    }

    @Test
    fun `results come back best-seeded first`() = runTest {
        server.results = listOf(result("thin", 2), result("healthy", 40), result("middling", 9))

        val outcome = source.search(SearchQuery("x"), limit = 10, after = null)

        val titles = (outcome as SearchOutcome.Success).page.items.map { it.title }
        assertEquals(listOf("healthy", "middling", "thin"), titles)
    }

    /**
     * Seeders and size are the subtitle because they are what the choice is made on. A result
     * with no seeders will never play, however good its name looks.
     */
    @Test
    fun `the subtitle carries seeders and size`() = runTest {
        server.results = listOf(result("a film", seeders = 24, size = 1_740_000_000))

        val outcome = source.search(SearchQuery("x"), limit = 10, after = null)

        val hit = (outcome as SearchOutcome.Success).page.items.single()
        assertTrue("got: ${hit.subtitle}", hit.subtitle!!.contains("24 seeders"))
        assertTrue("got: ${hit.subtitle}", hit.subtitle!!.contains("1.74\u00A0GB"))
    }

    @Test
    fun `a torrent hit carries its magnet for the server to add`() = runTest {
        server.results = listOf(result("a film", 5))

        val outcome = source.search(SearchQuery("x"), limit = 10, after = null)

        val hit = (outcome as SearchOutcome.Success).page.items.single() as SearchHit.Torrent
        assertTrue((hit.link as TorrentLink.Magnet).uri.startsWith("magnet:"))
    }

    /**
     * The home server is only reachable at home or over wg-home, so being unable to reach it is
     * the ordinary case of being elsewhere. It must surface as a failure the UI can explain, not
     * as an empty result that looks like "nothing found".
     */
    @Test
    fun `an unreachable server is a failure, not an empty list`() = runTest {
        server.failure = "could not reach the home server"

        val outcome = source.search(SearchQuery("x"), limit = 10, after = null)

        assertTrue("expected Failure, got $outcome", outcome is SearchOutcome.Failure)
    }

    /** Prowlarr answers in one shot, so a second page would repeat the first. */
    @Test
    fun `there is no second page to fetch`() = runTest {
        server.results = listOf(result("a film", 5))

        val outcome = source.search(SearchQuery("x"), limit = 10, after = com.dewijones92.totum.common.PageToken("2"))

        assertEquals(emptyList<SearchHit>(), (outcome as SearchOutcome.Success).page.items)
    }

    @Test
    fun `the everything search leaves audiobooks to their own section`() = runTest {
        server.results = listOf(
            result("Dorn 2021 1080p", 9),
            result("Dorn - Frida Halvard [M4B]", 4).copy(audiobook = true),
        )

        val hits = (source.search(SearchQuery("dorn"), limit = 10, after = null) as SearchOutcome.Success).page.items
        val books = (
            TorrentSearchSource(server, category = TorrentCategory.AUDIOBOOKS)
                .search(SearchQuery("dorn"), limit = 10, after = null) as SearchOutcome.Success
            ).page.items

        assertEquals(listOf("Dorn 2021 1080p"), hits.map { it.title })
        assertEquals(2, books.size)
    }

    @Test
    fun `a result whose site does not report seeders does not claim a seeder count`() = runTest {
        server.results = listOf(
            result("Dorn - Frida Halvard [M4B]", 1).copy(seedersReported = false, indexer = "AudioBook Bay"),
        )

        val hit = (source.search(SearchQuery("dorn"), limit = 10, after = null) as SearchOutcome.Success)
            .page.items.filterIsInstance<SearchHit.Torrent>().single()

        assertEquals("1\u00A0GB · AudioBook Bay", hit.subtitle)
        assertTrue(hit.trust.toString(), hit.trust.any { it.startsWith("❔ Seeders not reported by AudioBook Bay") })
        assertTrue(hit.trust.toString(), hit.trust.none { it.contains("seeding") })
    }

    @Test
    fun `a hit's picture is the site's poster, else the poster for its IMDb id`() = runTest {
        server.results = listOf(
            result("Dorn - Frida Halvard [M4B]", 1).copy(posterUrl = "https://i.ibb.co/x/folder.jpg"),
            result("Dorn 2021 1080p", 9).copy(imdbId = "tt1160419"),
            result("Dorn unknown", 3),
        )

        val hits = (source.search(SearchQuery("dorn"), limit = 10, after = null) as SearchOutcome.Success)
            .page.items.associateBy { it.title }

        assertEquals("https://i.ibb.co/x/folder.jpg", hits.getValue("Dorn - Frida Halvard [M4B]").artworkUrl?.value)
        assertEquals(
            "https://images.metahub.space/poster/medium/tt1160419/img",
            hits.getValue("Dorn 2021 1080p").artworkUrl?.value,
        )
        assertEquals(null, hits.getValue("Dorn unknown").artworkUrl)
    }

    @Test
    fun `operator query sends clean base to server and filters by OR, exclusion and size`() = runTest {
        server.results = listOf(
            result("Amber Flux 2024 1080p HEVC", seeders = 40, size = 2_400_000_000),
            result("Amber Flux 2024 1080p x265", seeders = 30, size = 3_100_000_000),
            result("Amber Flux 2024 1080p H.265", seeders = 20, size = 1_800_000_000),
            result("Amber Flux 2024 1080p x264", seeders = 80, size = 2_000_000_000),
            result("Amber Flux 2024 HDCAM x265", seeders = 90, size = 1_500_000_000),
            result("Amber Flux 2024 2160p HEVC", seeders = 50, size = 8_000_000_000),
        )

        val outcome = source.search(
            SearchQuery("amber flux 2024 hevc OR 265 -cam <5gb"),
            limit = 10,
            after = null,
        ) as SearchOutcome.Success

        assertEquals(listOf("amber flux 2024"), server.searchedQueries)
        assertEquals(
            listOf(
                "Amber Flux 2024 1080p HEVC",
                "Amber Flux 2024 1080p x265",
                "Amber Flux 2024 1080p H.265",
            ),
            outcome.page.items.map { it.title },
        )
    }

    @Test
    fun `local operator filtering runs before limit so non-matching hits never crowd out matches`() = runTest {
        server.results = (1..5).map { n ->
            result("Amber Flux 2024 1080p x264 copy $n", seeders = 100 + n, size = 2_000_000_000)
        } + listOf(
            result("Amber Flux 2024 1080p HEVC", seeders = 15, size = 2_000_000_000),
            result("Amber Flux 2024 1080p x265", seeders = 10, size = 2_000_000_000),
        )

        val outcome = source.search(
            SearchQuery("amber flux 2024 hevc OR 265"),
            limit = 2,
            after = null,
        ) as SearchOutcome.Success

        assertEquals(
            listOf("Amber Flux 2024 1080p HEVC", "Amber Flux 2024 1080p x265"),
            outcome.page.items.map { it.title },
        )
    }

    @Test
    fun `pure top-level OR queries each branch, merges duplicates and applies exclusions`() = runTest {
        val sharedHash = "A".repeat(40)
        server.searchHandler = { query, _ ->
            when (query) {
                "amber flux" -> TorrentSearchResult.Success(
                    listOf(
                        TorrentResult(
                            "Amber Flux 2024 1080p WEB",
                            TorrentLink.Magnet("magnet:?xt=urn:btih:$sharedHash"),
                            seeders = 40,
                            sizeBytes = 2_000_000_000,
                            indexer = "TPB",
                        ),
                        result("Amber Flux 2024 HDCAM", seeders = 90),
                    ),
                )
                "slow otters" -> TorrentSearchResult.Success(
                    listOf(
                        TorrentResult(
                            "Amber Flux 2024 1080p WEB",
                            TorrentLink.Magnet("magnet:?xt=urn:btih:$sharedHash"),
                            seeders = 25,
                            sizeBytes = 2_000_000_000,
                            indexer = "YTS",
                        ),
                        result("Slow Otters 2023 1080p WEB", seeders = 30),
                    ),
                )
                else -> TorrentSearchResult.Success(emptyList())
            }
        }

        val outcome = source.search(
            SearchQuery("""("amber flux" OR "slow otters") -cam"""),
            limit = 10,
            after = null,
        ) as SearchOutcome.Success

        assertEquals(setOf("amber flux", "slow otters"), server.searchedQueries.toSet())
        assertEquals(
            listOf("Amber Flux 2024 1080p WEB", "Slow Otters 2023 1080p WEB"),
            outcome.page.items.map { it.title },
        )
    }

    @Test
    fun `when server hits arrive but local operators exclude them all, a note explains why`() = runTest {
        server.results = listOf(
            result("Amber Flux 2024 1080p x264", seeders = 40, size = 2_000_000_000),
            result("Amber Flux 2024 720p x264", seeders = 20, size = 1_000_000_000),
        )

        val outcome = source.search(
            SearchQuery("amber flux 2024 hevc OR 265"),
            limit = 10,
            after = null,
        ) as SearchOutcome.Success

        assertEquals(emptyList<SearchHit>(), outcome.page.items)
        assertEquals(1, outcome.notes.size)
        assertTrue(outcome.notes.single(), outcome.notes.single().startsWith("🔍 2 result(s) arrived"))
    }

    private fun streamingSource(updates: (String) -> Flow<TorrentSearchResult>) = TorrentSearchSource(
        object : HomeTorrentServer by server {
            override fun searchUpdates(query: String, category: TorrentCategory): Flow<TorrentSearchResult> =
                updates(query)
        },
    )

    @Test
    fun `fast empty OR branch stays waiting until slower torrent branch returns hits`() = runTest {
        val streaming = streamingSource { query ->
            flow {
                when (query) {
                    "amber flux" -> emit(TorrentSearchResult.Success(emptyList()))
                    "slow otters" -> {
                        delay(1_000L)
                        emit(TorrentSearchResult.Success(listOf(result("Slow Otters 2023 1080p WEB", seeders = 30))))
                    }
                    else -> emit(TorrentSearchResult.Success(emptyList()))
                }
            }
        }

        val outcomes = streaming.updates(SearchQuery("""("amber flux" OR "slow otters")"""), limit = 10).toList()

        assertTrue("expected intermediate waiting update: $outcomes", outcomes.size >= 2)
        val first = outcomes.first() as SearchOutcome.Success
        assertTrue(first.page.items.isEmpty())
        assertEquals(listOf(WAITING_MORE_RESULTS), first.stillWaitingFor)
        assertTrue(outcomes.dropLast(1).all { it is SearchOutcome.Success && it.stillWaitingFor.isNotEmpty() })
        val last = outcomes.last() as SearchOutcome.Success
        assertEquals(listOf("Slow Otters 2023 1080p WEB"), last.page.items.map { it.title })
        assertTrue(last.stillWaitingFor.isEmpty())
    }

    @Test
    fun `fast failing OR branch stays waiting instead of failing before slower torrent branch succeeds`() = runTest {
        val streaming = streamingSource { query ->
            flow {
                when (query) {
                    "amber flux" -> emit(TorrentSearchResult.Failure("indexer timed out"))
                    "slow otters" -> {
                        delay(1_000L)
                        emit(TorrentSearchResult.Success(listOf(result("Slow Otters 2023 1080p WEB", seeders = 30))))
                    }
                    else -> emit(TorrentSearchResult.Success(emptyList()))
                }
            }
        }

        val outcomes = streaming.updates(SearchQuery("""("amber flux" OR "slow otters")"""), limit = 10).toList()

        assertTrue(
            "must not fail while another branch is still pending: $outcomes",
            outcomes.none { it is SearchOutcome.Failure },
        )
        val first = outcomes.first() as SearchOutcome.Success
        assertTrue(first.page.items.isEmpty())
        assertEquals(listOf(WAITING_MORE_RESULTS), first.stillWaitingFor)
        val last = outcomes.last() as SearchOutcome.Success
        assertEquals(listOf("Slow Otters 2023 1080p WEB"), last.page.items.map { it.title })
        assertTrue(last.stillWaitingFor.isEmpty())
    }

    @Test
    fun `when all torrent OR branches fail, failure is emitted once all branches finish`() = runTest {
        val streaming = streamingSource { query ->
            flow {
                when (query) {
                    "amber flux" -> emit(TorrentSearchResult.Failure("first branch failed"))
                    "slow otters" -> {
                        delay(1_000L)
                        emit(TorrentSearchResult.Failure("second branch failed"))
                    }
                    else -> emit(TorrentSearchResult.Failure("unexpected"))
                }
            }
        }

        val outcomes = streaming.updates(SearchQuery("""("amber flux" OR "slow otters")"""), limit = 10).toList()

        assertTrue("expected waiting updates before final failure: $outcomes", outcomes.size >= 2)
        assertTrue(outcomes.dropLast(1).all { it is SearchOutcome.Success && it.stillWaitingFor.isNotEmpty() })
        val last = outcomes.last() as SearchOutcome.Failure
        assertEquals("first branch failed", last.detail)
    }
}

/**
 * Parsing Prowlarr's real response shape.
 *
 * Separate from the adapter tests because this is where a live API surprised me: `magnetUrl` is
 * NOT a magnet, it is a download-proxy URL carrying the API key, and `guid` is where the magnet
 * actually lives. Captured from the running service on 2026-08-01 rather than from documentation.
 */
class ProwlarrShapeTest {

    private val realShape = """
        [{
          "title": "Dragnet  (Crime Drama 1954)  Jack Webb  720p",
          "seeders": 4,
          "size": 1011075711,
          "indexer": "The Pirate Bay",
          "magnetUrl": "http://prowlarr:9696/1/download?apikey=SECRET&link=abc",
          "guid": "magnet:?xt=urn:btih:3D20C3419D1C4012E2AD431480EFD530DAF8EFCC"
        }]
    """.trimIndent()

    @Test
    fun `the magnet is taken from the field that IS one, not the one named like one`() {
        val parsed = parseProwlarr(realShape)!!

        val result = parsed.single()
        assertTrue(
            "must not hand the streaming server a download-proxy URL: ${result.link}",
            (result.link as? TorrentLink.Magnet)?.uri?.startsWith("magnet:") == true,
        )
        assertEquals(4, result.seeders)
        assertEquals(1_011_075_711L, result.sizeBytes)
        assertEquals("The Pirate Bay", result.indexer)
    }

    /**
     * The crash this prevents was real, on a device, mid-search (2026-08-01). Both services
     * behind the home gate answer an unknown path with their own web UI and HTTP 200, so a
     * misrouted request arrives as HTML — and parsing that as JSON threw straight up through
     * the search coroutine and killed the app. A search that cannot be read is a failed search.
     */
    @Test
    fun `a result whose page address ends in its info hash still gets a magnet`() {
        val hash = "B84153225C3112B9B386E30846FD1DA1F1E2C3A4"
        val yts = """[{"title":"Night of the Living Dead (1968) 1080p",""" +
            """"guid":"https://yts.gg/torrent/download/$hash",""" +
            """"magnetUrl":"http://prowlarr:9696/2/download?apikey=k","seeders":13,"size":1,"indexer":"YTS"},""" +
            """{"title":"No hash here","guid":"https://example.test/page/42","seeders":5,"size":1}]"""

        val parsed = parseProwlarr(yts)!!

        assertEquals(listOf("Night of the Living Dead (1968) 1080p"), parsed.map { it.title })
        assertEquals(
            TorrentLink.Magnet("magnet:?xt=urn:btih:$hash&dn=Night%20of%20the%20Living%20Dead%20%281968%29%201080p"),
            parsed.single().link,
        )
    }

    @Test
    fun `an audiobook result says so, and AudioBook Bay's placeholder seeders are not reported as health`() {
        val body = """[{"title":"Dorn - Frida Halvard [M4B]",""" +
            """"downloadUrl":"http://prowlarr:9696/11/download?apikey=k&link=x","seeders":1,"leechers":1,""" +
            """"size":1,"indexer":"AudioBook Bay","categories":[{"id":3030},{"id":146173}]},""" +
            """{"title":"Dorn 2021 1080p","guid":"magnet:?xt=urn:btih:${"A".repeat(40)}","seeders":9,"size":1,""" +
            """"indexer":"The Pirate Bay","categories":[{"id":2000}]}]"""

        val parsed = parseProwlarr(body)!!

        assertEquals(listOf(true, false), parsed.map { it.audiobook })
        assertEquals(listOf(false, true), parsed.map { it.seedersReported })
    }

    @Test
    fun `a body that is not JSON is null, never an exception`() {
        assertNull(parseProwlarr("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"/>"))
        assertNull(parseProwlarr(""))
    }

    /** Valid JSON of the wrong SHAPE is equally not a search response. */
    @Test
    fun `a JSON object rather than an array is null`() {
        assertNull(parseProwlarr("""{"error":"unauthorised"}"""))
    }

    @Test
    fun `a result with no magnet anywhere is dropped rather than half-built`() {
        val noMagnet = """[{"title":"x","seeders":1,"size":1,"magnetUrl":"http://prowlarr/1/download?apikey=S"}]"""

        assertEquals(emptyList<TorrentResult>(), parseProwlarr(noMagnet))
    }

    @Test
    fun `a 1337x result with only the indexer's download link is kept, without the key in it`() {
        val leet = """[{"title":"Night of the Living Dead (1968) [BluRay] [1080p]",""" +
            """"guid":"https://1337x.to/torrent/3714507/Night-of-the-Living-Dead-1968/",""" +
            """"downloadUrl":"http://prowlarr:9696/4/download?apikey=SECRET&link=bTRzVk5Y&file=Night",""" +
            """"seeders":120,"size":1623497637,"indexer":"1337x"}]"""

        val parsed = parseProwlarr(leet)!!.single()

        assertEquals(TorrentLink.ViaIndexer("/4/download?link=bTRzVk5Y&file=Night"), parsed.link)
        assertEquals(120, parsed.seeders)
    }

    @Test
    fun `a result carries the site's poster or its IMDb id`() {
        val body = """[{"title":"Dorn - Frida Halvard [M4B]",""" +
            """"guid":"magnet:?xt=urn:btih:${"A".repeat(40)}","seeders":1,""" +
            """"size":1,"indexer":"AudioBook Bay","posterUrl":"https://i.ibb.co/x/folder.jpg","imdbId":0},""" +
            """{"title":"Dorn 2021 1080p","guid":"magnet:?xt=urn:btih:${"B".repeat(40)}","seeders":9,"size":1,""" +
            """"indexer":"The Pirate Bay","imdbId":1160419}]"""

        val parsed = parseProwlarr(body)!!

        assertEquals(listOf("https://i.ibb.co/x/folder.jpg", null), parsed.map { it.posterUrl })
        assertEquals(listOf(null, "tt1160419"), parsed.map { it.imdbId })
    }
}
