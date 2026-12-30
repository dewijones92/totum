package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyQueryOperatorsTest {

    private fun hit(query: String, vararg fields: String?, sizeBytes: Long? = null) =
        FuzzyMatch.matches(query, fields.toList(), sizeBytes)

    @Test
    fun `uppercase OR binds tighter than space AND for phone-friendly queries`() {
        val query = "amber flux 2024 hevc OR 265"

        assertTrue(hit(query, "Amber Flux 2024 1080p HEVC"))
        assertTrue(hit(query, "Amber Flux 2024 1080p x265"))
        assertTrue(hit(query, "Amber Flux 2024 1080p H.265"))
        assertFalse(hit(query, "Amber Flux 2024 1080p x264"))
        assertFalse(hit(query, "Slow Otters 2024 1080p HEVC"))
        assertFalse(hit(query, "Amber Flux 2023 1080p HEVC"))
    }

    @Test
    fun `chained OR and pipe alternatives work with or without spaces`() {
        val chained = "amber flux 2024 hevc OR x265 OR 265"
        val piped = "amber flux 2024 hevc|265"

        assertTrue(hit(chained, "Amber Flux 2024 1080p HEVC"))
        assertTrue(hit(chained, "Amber Flux 2024 1080p x265"))
        assertTrue(hit(piped, "Amber Flux 2024 1080p HEVC"))
        assertTrue(hit(piped, "Amber Flux 2024 1080p H.265"))
        assertFalse(hit(piped, "Amber Flux 2024 1080p x264"))
    }

    @Test
    fun `lowercase or stays an ordinary word`() {
        assertTrue(hit("now or never", "Now or Never"))
        assertFalse(hit("now or never", "Now Only"))
        assertFalse(hit("now or never", "Never Alone"))
        assertFalse(FuzzyMatch.query("now or never").hasOperators)
    }

    @Test
    fun `parentheses group multi-word OR branches and negations`() {
        assertTrue(hit("""("amber flux" OR "slow otters") 2024""", "Amber Flux 2024 1080p"))
        assertTrue(hit("""("amber flux" OR "slow otters") 2024""", "Slow Otters 2024 1080p"))
        assertFalse(hit("""("amber flux" OR "slow otters") 2024""", "Amber Flux 2023 1080p"))

        assertTrue(hit("(red boat OR blue train) -cam", "Red Boat 2024"))
        assertTrue(hit("(red boat OR blue train) -cam", "Blue Train 2024"))
        assertFalse(hit("(red boat OR blue train) -cam", "Red Train 2024"))
        assertFalse(hit("(red boat OR blue train) -cam", "Red Boat 2024 CAM"))

        assertTrue(hit("amber -(cam OR ts)", "Amber Flux 2024 WEB"))
        assertFalse(hit("amber -(cam OR ts)", "Amber Flux 2024 HDCAM"))
        assertFalse(hit("amber -(cam OR ts)", "Amber Flux 2024 TS"))
    }

    @Test
    fun `exclusions hide matches while hyphenated words and bare dashes stay normal`() {
        assertTrue(hit("amber flux -cam", "Amber Flux 2024 1080p WEB"))
        assertFalse(hit("amber flux -cam", "Amber Flux 2024 HDCAM"))
        assertFalse(hit("""amber -"low quality"""", "Amber Flux Low Quality"))
        assertTrue(hit("""amber -"low quality"""", "Amber Flux High Quality"))

        assertTrue(hit("sci-fi", "Classic Sci-Fi Stories"))
        assertTrue(hit("sci-fi", "Sci Fi Anthology"))
        assertFalse(FuzzyMatch.query("sci-fi").hasOperators)

        assertTrue(hit("amber -", "Amber Flux"))
        assertTrue(hit("-cam", "Amber Flux 2024 WEB"))
        assertFalse(hit("-cam", "Amber Flux 2024 CAM"))
    }

    @Test
    fun `quoted phrases require consecutive normalised tokens inside one field`() {
        assertTrue(hit(""""amber flux"""", "Amber Flux 2024"))
        assertTrue(hit(""""amber flux"""", "The Amber-Flux Story"))
        assertFalse(hit(""""amber flux"""", "Amber and Flux"))
        assertFalse(hit(""""amber flux"""", "Flux Amber"))
        assertFalse(hit(""""amber flux"""", "Amber", "Flux"))
    }

    @Test
    fun `codec and resolution synonyms match their twins without false positives`() {
        assertTrue(hit("amber hevc", "Amber Flux 2024 x265"))
        assertTrue(hit("amber hevc", "Amber Flux 2024 H.265"))
        assertTrue(hit("amber hevc", "Amber Flux 2024 H265"))
        assertTrue(hit("amber hevc", "Amber Flux 2024 265"))
        assertFalse(hit("amber hevc", "Amber Flux 2024 2650"))
        assertFalse(hit("amber hevc", "Amber Flux 2024 x264"))

        assertTrue(hit("amber 265", "Amber Flux 2024 HEVC"))
        assertTrue(hit("amber h.265", "Amber Flux 2024 x265"))

        assertTrue(hit("amber avc", "Amber Flux 2024 x264"))
        assertTrue(hit("amber x264", "Amber Flux 2024 H.264"))
        assertTrue(hit("amber 4k", "Amber Flux 2024 2160p"))
        assertTrue(hit("amber uhd", "Amber Flux 2024 4K"))
        assertTrue(hit("amber 1080p", "Amber Flux 2024 FHD"))
        assertTrue(hit("amber fhd", "Amber Flux 2024 1080p"))

        assertTrue(hit("amber hd", "Amber Flux 2024 720p"))
        assertTrue(hit("amber 720p", "Amber Flux 2024 720p"))
        assertFalse(hit("amber 720p", "Amber Flux 2024 Full HD 1080p"))
        assertFalse(hit("amber 720p", "Amber Flux 2024 HDTV"))
    }

    @Test
    fun `size filters compare bytes when supplied and stay transparent when absent`() {
        val twoGb = 2_000_000_000L
        val fiveGb = 5_000_000_000L
        val halfGb = 500_000_000L

        assertTrue(hit("amber <5gb", "Amber Flux", sizeBytes = twoGb))
        assertFalse(hit("amber <5gb", "Amber Flux", sizeBytes = fiveGb))
        assertTrue(hit("amber <=5gb", "Amber Flux", sizeBytes = fiveGb))
        assertTrue(hit("amber >500mb", "Amber Flux", sizeBytes = twoGb))
        assertFalse(hit("amber >500mb", "Amber Flux", sizeBytes = halfGb))
        assertTrue(hit("amber >=500mb", "Amber Flux", sizeBytes = halfGb))
        assertTrue(hit("amber <=2.5gb", "Amber Flux", sizeBytes = twoGb))
        assertTrue(hit("amber <5gb", "Amber Flux", sizeBytes = null))
    }

    @Test
    fun `malformed operators degrade gracefully without throwing`() {
        assertTrue(hit(""""amber flux""", "Amber Flux 2024"))
        assertTrue(hit("OR amber", "Amber Flux"))
        assertTrue(hit("amber OR", "Amber Flux"))
        assertTrue(hit("hevc OR OR 265", "Amber Flux x265"))
        assertTrue(hit("(amber flux", "Amber Flux 2024"))
        assertTrue(hit("amber flux)", "Amber Flux 2024"))
        assertFalse(FuzzyMatch.hasTerms("()"))
        assertFalse(FuzzyMatch.hasTerms("OR"))
        assertFalse(FuzzyMatch.hasTerms("|"))
        assertFalse(FuzzyMatch.hasTerms("-"))
    }

    @Test
    fun `query shape describes operators without leaking raw words`() {
        val query = FuzzyMatch.query(""""amber flux" 2024 hevc OR 265 -cam <5gb""")
        val description = query.describeShape()

        assertTrue(query.hasOperators)
        assertTrue(description.contains("phrases=1"))
        assertTrue(description.contains("or=1"))
        assertTrue(description.contains("exclude=1"))
        assertTrue(description.contains("size=1"))
        assertFalse(description.contains("amber"))
        assertFalse(description.contains("cam"))
    }

    @Test
    fun `fuzzyFiltered supports size filters and keeps order`() {
        val items = listOf(
            "Amber Flux 2024 4K" to 8_000_000_000L,
            "Amber Flux 2024 1080p HEVC" to 2_100_000_000L,
            "Amber Flux 2024 720p x265" to 900_000_000L,
        )

        val kept = items.fuzzyFiltered("amber hevc <5gb", sizeBytes = { it.second }) { listOf(it.first) }

        assertEquals(
            listOf("Amber Flux 2024 1080p HEVC", "Amber Flux 2024 720p x265"),
            kept.map { it.first },
        )
    }
}
