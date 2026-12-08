package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.MediaContentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFoldsTest {

    private data class Entry(val id: String, val title: String? = null)

    private fun fold(entries: List<Entry>) = DownloadFolds.fold(entries, Entry::id, Entry::title)

    private fun files(hash: String, count: Int, from: Int = 1, name: String? = "Some.Discography.FLAC") =
        (from until from + count).map { Entry("torrent:$hash:$it", name) }

    @Test
    fun `one hundred and eighty nine files of one torrent are one row`() {
        val rows = fold(files("aaa", 189))

        assertEquals(1, rows.size)
        val group = rows.single() as Folded.Many
        assertEquals("aaa", group.hash)
        assertEquals(189, group.entries.size)
    }

    @Test
    fun `a group wears its files' kind emoji, and the books when they differ or say nothing`() {
        val album = files("aaa", 3)
        val kinds = mapOf(
            "torrent:aaa:1" to MediaContentKind.MUSIC,
            "torrent:aaa:2" to MediaContentKind.MUSIC,
            "torrent:aaa:3" to MediaContentKind.MUSIC,
        )
        val emojiOf = { entries: List<Entry>, kinds: Map<String, MediaContentKind> ->
            (DownloadFolds.fold(entries, Entry::id, Entry::title) { kinds[it.id] }.single() as Folded.Many).emoji
        }

        assertEquals("🎵", emojiOf(album, kinds))
        assertEquals("🎧", emojiOf(album, kinds.mapValues { MediaContentKind.AUDIOBOOK }))
        assertEquals("📺", emojiOf(album, kinds.mapValues { MediaContentKind.STANDARD }))
        assertEquals("a mixed group", "📚", emojiOf(album, kinds + ("torrent:aaa:2" to MediaContentKind.STANDARD)))
        assertEquals("no kinds known", "📚", emojiOf(album, emptyMap()))
        assertEquals("📚", (fold(album).single() as Folded.Many).emoji)
    }

    @Test
    fun `a torrent with a single file stays a plain row`() {
        val rows = fold(files("aaa", 1))

        assertEquals(listOf<Folded<Entry>>(Folded.One(Entry("torrent:aaa:1", "Some.Discography.FLAC"))), rows)
    }

    @Test
    fun `a group sits where its first file was and other rows keep their order`() {
        val video = Entry("yt-1", "A video")
        val episode = Entry("podcast-1")
        val rows = fold(listOf(video) + files("aaa", 2) + listOf(episode) + files("aaa", 1, from = 3))

        assertEquals(3, rows.size)
        assertEquals(Folded.One(video), rows[0])
        assertEquals(3, (rows[1] as Folded.Many).entries.size)
        assertEquals(Folded.One(episode), rows[2])
    }

    @Test
    fun `two torrents are two groups and a member keeps its order inside`() {
        val rows = fold(files("aaa", 2) + files("bbb", 2) + files("aaa", 1, from = 3))

        assertEquals(2, rows.size)
        val first = rows[0] as Folded.Many
        assertEquals(listOf("torrent:aaa:1", "torrent:aaa:2", "torrent:aaa:3"), first.entries.map { it.id })
        assertEquals("bbb", (rows[1] as Folded.Many).hash)
    }

    @Test
    fun `non torrent rows are never grouped even when their ids are alike`() {
        val rows = fold(listOf(Entry("yt-1"), Entry("yt-1b"), Entry("yt-1c")))

        assertTrue(rows.all { it is Folded.One })
    }

    @Test
    fun `the group is named after the torrent and ignores a file that has no name`() {
        val entries = listOf(Entry("torrent:aaa:1", null), Entry("torrent:aaa:2", "Some.Show.S01.1080p-GROUP"))

        val group = fold(entries).single() as Folded.Many

        assertEquals("Some Show", group.title)
    }

    @Test
    fun `a group with no names at all still has a readable title`() {
        val group = fold(listOf(Entry("torrent:abcdef0123456789:1"), Entry("torrent:abcdef0123456789:2"))).single()

        assertEquals("abcdef012345", (group as Folded.Many).title)
    }

    @Test
    fun `finished files are counted per torrent`() {
        val counts = DownloadFolds.finishedCounts(
            listOf("torrent:aaa:1", "torrent:aaa:2", "torrent:aaa:2", "torrent:bbb:7", "yt-1"),
        )

        assertEquals(mapOf("aaa" to 2, "bbb" to 1), counts)
    }

    @Test
    fun `progress counts finished files as whole and running ones by their fraction`() {
        assertEquals(0.5f, DownloadFolds.progress(finished = 18, total = 36, inFlight = List(18) { null })!!, 0.0001f)
        assertEquals(
            (18 + 0.5f + 0.5f) / 20f,
            DownloadFolds.progress(finished = 18, total = 20, inFlight = listOf(0.5f, 0.5f))!!,
            0.0001f,
        )
    }

    @Test
    fun `progress is unknown when there is nothing to measure against`() {
        assertNull(DownloadFolds.progress(finished = 0, total = 0, inFlight = emptyList()))
    }

    @Test
    fun `progress never passes one even when the counts disagree`() {
        assertEquals(1f, DownloadFolds.progress(finished = 5, total = 4, inFlight = listOf(1f))!!, 0f)
    }
}
