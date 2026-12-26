package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.Duration
import java.time.Instant

class PublishedAgeTest {

    private val now = Instant.parse("2026-09-06T16:00:00Z")

    @Test
    fun `reads YouTube's long wording`() {
        assertEquals(now.minus(Duration.ofHours(2)), PublishedAge.parse("2 hours ago", now))
        assertEquals(now.minus(Duration.ofDays(3)), PublishedAge.parse("Streamed 3 days ago", now))
        assertEquals(now.minus(Duration.ofDays(14)), PublishedAge.parse("Premiered 2 weeks ago", now))
        assertEquals(now.minus(Duration.ofDays(365)), PublishedAge.parse("1 year ago", now))
        assertEquals(now.minus(Duration.ofDays(150)), PublishedAge.parse("5 months ago", now))
    }

    @Test
    fun `reads the abbreviated wording the TV surfaces use`() {
        // Seen verbatim in a queue row on the emulator, 2026-09-06.
        assertEquals(now.minus(Duration.ofDays(11 * 365)), PublishedAge.parse("11y ago", now))
        assertEquals(now.minus(Duration.ofDays(3)), PublishedAge.parse("3d ago", now))
        assertEquals(now.minus(Duration.ofMinutes(45)), PublishedAge.parse("45m ago", now))
        assertEquals(now.minus(Duration.ofDays(150)), PublishedAge.parse("5mo ago", now))
    }

    @Test
    fun `wording it does not know is null, never a guess`() {
        assertNull(PublishedAge.parse("Scheduled for 9 Sep 2026", now))
        assertNull(PublishedAge.parse("LIVE", now))
        assertNull(PublishedAge.parse("", now))
    }

    @Test
    fun `writes the age in YouTube's words and units`() {
        assertEquals("just now", PublishedAge.text(now.minusSeconds(30), now))
        assertEquals("1 minute ago", PublishedAge.text(now.minus(Duration.ofMinutes(1)), now))
        assertEquals("2 hours ago", PublishedAge.text(now.minus(Duration.ofHours(2)), now))
        assertEquals("6 days ago", PublishedAge.text(now.minus(Duration.ofDays(6)), now))
        assertEquals("2 weeks ago", PublishedAge.text(now.minus(Duration.ofDays(14)), now))
        assertEquals("5 months ago", PublishedAge.text(now.minus(Duration.ofDays(150)), now))
        assertEquals("11 years ago", PublishedAge.text(now.minus(Duration.ofDays(11 * 365 + 100)), now))
    }

    @Test
    fun `a date with no time of day is Today, Yesterday or whole days and more, never hours`() {
        val morning = Instant.parse("2026-11-25T06:03:00Z")
        val utc = java.time.ZoneOffset.UTC
        val lastNight = PublishedAge.ofDay(java.time.LocalDate.of(2026, 11, 24))

        assertEquals("Yesterday", PublishedAge.text(lastNight, morning, utc))
        assertEquals("Today", PublishedAge.text(PublishedAge.ofDay(java.time.LocalDate.of(2026, 11, 25)), morning, utc))
        val earlier = PublishedAge.ofDay(java.time.LocalDate.of(2026, 11, 20))
        val lastQuarter = PublishedAge.ofDay(java.time.LocalDate.of(2026, 8, 25))
        val lastYear = PublishedAge.ofDay(java.time.LocalDate.of(2025, 11, 20))
        assertEquals("5 days ago", PublishedAge.text(earlier, morning, utc))
        assertEquals("3 months ago", PublishedAge.text(lastQuarter, morning, utc))
        assertEquals("1 year ago", PublishedAge.text(lastYear, morning, utc))
    }

    @Test
    fun `a day-only date is judged against the viewer's own day, not UTC`() {
        val justAfterMidnightInLondon = Instant.parse("2026-11-25T00:30:00Z")
        val london = java.time.ZoneId.of("Europe/London")
        val tokyo = java.time.ZoneId.of("Asia/Tokyo")
        val day = PublishedAge.ofDay(java.time.LocalDate.of(2026, 11, 25))

        assertEquals("Today", PublishedAge.text(day, justAfterMidnightInLondon, london))
        assertEquals("Today", PublishedAge.text(day, justAfterMidnightInLondon, tokyo))
    }

    @Test
    fun `an exact time is still in hours, even one near noon`() {
        val at = Instant.parse("2026-11-25T11:59:59Z")
        val later = Instant.parse("2026-11-25T14:00:00Z")
        assertEquals("2 hours ago", PublishedAge.text(at, later, java.time.ZoneOffset.UTC))
    }

    @Test
    fun `the label grows as time passes — the whole point`() {
        val at = PublishedAge.parse("2 hours ago", now)!!
        assertEquals("2 hours ago", PublishedAge.text(at, now))
        assertEquals("3 hours ago", PublishedAge.text(at, now.plus(Duration.ofHours(1))))
        assertEquals("1 day ago", PublishedAge.text(at, now.plus(Duration.ofHours(23))))
    }

    @Test
    fun `a future instant reads as just now rather than a negative age`() {
        assertEquals("just now", PublishedAge.text(now.plusSeconds(90), now))
    }

    private val bare = MediaItem(
        id = MediaItemId("v1"),
        sourceId = SourceId("s"),
        title = placeholderTitleFor(MediaItemId("v1")),
        publishedAt = null,
        duration = null,
    )

    @Test
    fun `anchoring turns wording into an instant and leaves an existing instant alone`() {
        val worded = bare.copy(publishedText = "2 hours ago")
        assertEquals(now.minus(Duration.ofHours(2)), worded.anchoringPublishedAt(now).publishedAt)
        val dated = worded.copy(publishedAt = now.minus(Duration.ofDays(1)))
        assertEquals(now.minus(Duration.ofDays(1)), dated.anchoringPublishedAt(now).publishedAt)
        assertNull(bare.anchoringPublishedAt(now).publishedAt)
    }

    @Test
    fun `a queue row learns the chapters it lacks, and keeps its own`() {
        val chapters = listOf(
            Chapter(kotlin.time.Duration.ZERO, "Intro"),
            Chapter(kotlin.time.Duration.parse("1m"), "Main")
        )
        val resolved = bare.copy(chapters = chapters)

        assertEquals(chapters, bare.fillingSilenceFrom(resolved).chapters)
        val own = listOf(Chapter(kotlin.time.Duration.ZERO, "Mine"))
        assertEquals(own, bare.copy(chapters = own).fillingSilenceFrom(resolved).chapters)
    }

    @Test
    fun `a queue row fills only the facts it lacks from what resolved`() {
        val resolved = bare.copy(
            title = "Big Buck Bunny",
            publishedAt = now.minus(Duration.ofDays(400)),
            author = "Blender",
            duration = kotlin.time.Duration.parse("10m"),
        )
        val learned = bare.fillingSilenceFrom(resolved)
        assertEquals("Big Buck Bunny", learned.title)
        assertEquals(resolved.publishedAt, learned.publishedAt)
        assertEquals("Blender", learned.author)
        assertEquals(resolved.duration, learned.duration)

        val knowing = bare.copy(title = "My own title", author = "Me")
        val kept = knowing.fillingSilenceFrom(resolved)
        assertEquals("My own title", kept.title)
        assertEquals("Me", kept.author)
        assertEquals(resolved.publishedAt, kept.publishedAt)
    }

    /**
     * The publisher fills like every other silence — and it was the one field this function was not
     * given when its sibling `withStreamFrom` was (2026-09-21).
     *
     * The consequence was worse than a missing name: "nothing to learn" is signalled by returning
     * the same instance, and the caller logs *"its row already knew everything"* on that signal. So
     * a row lacking a publisher, meeting a resolution that had one, would have logged that it knew
     * everything while dropping the one thing it had just been told.
     */
    @Test
    fun `a row with no publisher learns one, and says it learned something`() {
        val resolved = bare.copy(title = "Ep 214", publisher = "Gatehanger")

        val learned = bare.fillingSilenceFrom(resolved)

        assertEquals("Gatehanger", learned.publisher)
        assertNotSame("returning the same instance means \"nothing to learn\", which would be a lie", bare, learned)
    }

    /** And a publisher the row already has is not overwritten by a resolution that disagrees. */
    @Test
    fun `a publisher the row already had stands`() {
        val knowing = bare.copy(publisher = "Gatehanger")

        assertEquals("Gatehanger", knowing.fillingSilenceFrom(bare.copy(publisher = "Someone Else")).publisher)
    }

    @Test
    fun `nothing to learn returns the same instance, so a caller can skip the write`() {
        val full = bare.copy(title = "T", author = "A", publishedAt = now, duration = kotlin.time.Duration.parse("1m"))
        assertSame(full, full.fillingSilenceFrom(bare))
    }

    @Test
    fun `a fresh video is dated by its relative wording, an older one by its day`() {
        val now = Instant.parse("2026-10-31T11:25:00Z")
        val today = java.time.LocalDate.of(2026, 10, 31)

        assertEquals(Instant.parse("2026-10-31T10:25:00Z"), PublishedAge.best(today, "1 hour ago", now))
        assertEquals(
            Instant.parse("2026-10-06T12:00:00Z"),
            PublishedAge.best(java.time.LocalDate.of(2026, 10, 6), "3 weeks ago", now),
        )
        assertEquals(Instant.parse("2026-10-31T12:00:00Z"), PublishedAge.best(today, null, now))
        assertEquals(Instant.parse("2026-10-10T11:25:00Z"), PublishedAge.best(null, "3 weeks ago", now))
        assertEquals(null, PublishedAge.best(null, "Published on a Tuesday", now))
    }
}
