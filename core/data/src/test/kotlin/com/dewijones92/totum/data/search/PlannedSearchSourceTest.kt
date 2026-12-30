package com.dewijones92.totum.data.search

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannedSearchSourceTest {

    private fun video(id: String, title: String, subtitle: String? = null) = SearchHit.Video(
        title = title,
        subtitle = subtitle,
        artworkUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
        durationSeconds = 60,
    )

    @Test
    fun `plain query passes straight through without local filtering`() = runTest {
        val asked = mutableListOf<String>()
        val source = PlannedSearchSource(
            SearchSource { query, _, _ ->
                asked += query.value
                SearchOutcome.Success(Page(listOf(video("v1", "Unrelated Title")), PageToken("p2")))
            },
        )

        val outcome = source.search(SearchQuery("amber flux"), limit = 10, after = null) as SearchOutcome.Success

        assertEquals(listOf("amber flux"), asked)
        assertEquals(listOf("Unrelated Title"), outcome.page.items.map { it.title })
        assertEquals(PageToken("p2"), outcome.page.next)
    }

    @Test
    fun `shared base sends one clean query, filters locally and keeps next page token`() = runTest {
        val asked = mutableListOf<String>()
        val source = PlannedSearchSource(
            SearchSource { query, _, _ ->
                asked += query.value
                SearchOutcome.Success(
                    Page(
                        listOf(
                            video("v1", "Amber Flux 2024 1080p HEVC"),
                            video("v2", "Amber Flux 2024 1080p x264"),
                            video("v3", "Amber Flux 2024 CAM HEVC"),
                        ),
                        PageToken("next"),
                    ),
                )
            },
        )

        val outcome = source.search(SearchQuery("amber flux 2024 hevc OR 265 -cam"), limit = 10, after = null)
            as SearchOutcome.Success

        assertEquals(listOf("amber flux 2024"), asked)
        assertEquals(listOf("Amber Flux 2024 1080p HEVC"), outcome.page.items.map { it.title })
        assertEquals(PageToken("next"), outcome.page.next)
        assertTrue(outcome.notes.isEmpty())
    }

    @Test
    fun `pure top-level OR merges and deduplicates branches and applies local exclusions`() = runTest {
        val asked = mutableListOf<String>()
        val source = PlannedSearchSource(
            SearchSource { query, _, _ ->
                asked += query.value
                val hits = when (query.value) {
                    "red boat" -> listOf(
                        video("shared", "Red Boat and Blue Train"),
                        video("cam", "Red Boat CAM"),
                    )
                    "blue train" -> listOf(
                        video("shared", "Red Boat and Blue Train"),
                        video("train", "Blue Train Express"),
                    )
                    else -> emptyList()
                }
                SearchOutcome.Success(Page.last(hits))
            },
        )

        val outcome = source.updates(SearchQuery("(red boat OR blue train) -cam"), limit = 10)
            .toList()
            .last() as SearchOutcome.Success

        assertEquals(setOf("red boat", "blue train"), asked.toSet())
        assertEquals(
            setOf("Red Boat and Blue Train", "Blue Train Express"),
            outcome.page.items.map { it.title }.toSet(),
        )
        assertEquals(2, outcome.page.items.size)
    }

    @Test
    fun `when remote hits arrive but local filter hides all of them, a helpful note is attached`() = runTest {
        val source = PlannedSearchSource(
            SearchSource { _, _, _ ->
                SearchOutcome.Success(
                    Page.last(
                        listOf(
                            video("v1", "Amber Flux 2024 CAM"),
                            video("v2", "Amber Flux 2024 HDCAM"),
                        ),
                    ),
                )
            },
        )

        val outcome = source.search(SearchQuery("amber flux 2024 -cam"), limit = 10, after = null)
            as SearchOutcome.Success

        assertEquals(emptyList<SearchHit>(), outcome.page.items)
        assertEquals(1, outcome.notes.size)
        assertTrue(outcome.notes.single(), outcome.notes.single().startsWith("🔍 2 result(s) arrived"))
    }

    @Test
    fun `fast empty OR branch stays waiting until slower branch returns hits`() = runTest {
        val source = PlannedSearchSource(
            SearchSource { query, _, _ ->
                when (query.value) {
                    "red boat" -> SearchOutcome.Success(Page.last(emptyList()))
                    "blue train" -> {
                        delay(1_000L)
                        SearchOutcome.Success(Page.last(listOf(video("train", "Blue Train Express"))))
                    }
                    else -> SearchOutcome.Success(Page.last(emptyList()))
                }
            },
        )

        val outcomes = source.updates(SearchQuery("(red boat OR blue train)"), limit = 10).toList()

        assertTrue("expected intermediate waiting update: $outcomes", outcomes.size >= 2)
        val first = outcomes.first() as SearchOutcome.Success
        assertTrue(first.page.items.isEmpty())
        assertEquals(listOf(WAITING_MORE_RESULTS), first.stillWaitingFor)
        assertTrue(outcomes.dropLast(1).all { it is SearchOutcome.Success && it.stillWaitingFor.isNotEmpty() })
        val last = outcomes.last() as SearchOutcome.Success
        assertEquals(listOf("Blue Train Express"), last.page.items.map { it.title })
        assertTrue(last.stillWaitingFor.isEmpty())
    }

    @Test
    fun `fast failing OR branch stays waiting instead of failing before slower branch succeeds`() = runTest {
        val source = PlannedSearchSource(
            SearchSource { query, _, _ ->
                when (query.value) {
                    "red boat" -> SearchOutcome.Failure("branch timed out")
                    "blue train" -> {
                        delay(1_000L)
                        SearchOutcome.Success(Page.last(listOf(video("train", "Blue Train Express"))))
                    }
                    else -> SearchOutcome.Success(Page.last(emptyList()))
                }
            },
        )

        val outcomes = source.updates(SearchQuery("(red boat OR blue train)"), limit = 10).toList()

        assertTrue(
            "must not fail while another branch is still pending: $outcomes",
            outcomes.none { it is SearchOutcome.Failure },
        )
        val first = outcomes.first() as SearchOutcome.Success
        assertTrue(first.page.items.isEmpty())
        assertEquals(listOf(WAITING_MORE_RESULTS), first.stillWaitingFor)
        val last = outcomes.last() as SearchOutcome.Success
        assertEquals(listOf("Blue Train Express"), last.page.items.map { it.title })
        assertTrue(last.stillWaitingFor.isEmpty())
    }

    @Test
    fun `when all OR branches fail, failure is emitted once all branches finish`() = runTest {
        val source = PlannedSearchSource(
            SearchSource { query, _, _ ->
                when (query.value) {
                    "red boat" -> SearchOutcome.Failure("first branch failed")
                    "blue train" -> {
                        delay(1_000L)
                        SearchOutcome.Failure("second branch failed")
                    }
                    else -> SearchOutcome.Failure("unexpected")
                }
            },
        )

        val outcomes = source.updates(SearchQuery("(red boat OR blue train)"), limit = 10).toList()

        assertTrue("expected waiting updates before final failure: $outcomes", outcomes.size >= 2)
        assertTrue(outcomes.dropLast(1).all { it is SearchOutcome.Success && it.stillWaitingFor.isNotEmpty() })
        val last = outcomes.last() as SearchOutcome.Failure
        assertEquals("first branch failed", last.detail)
    }
}
