package com.dewijones92.totum.data.radio

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.SongOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class RadioPickerTest {

    private val now = 1_000L * DAY
    private val picker = RadioPicker(Random(7)) { now }

    private fun song(id: String, artist: String? = "artist of $id") = MusicSong(
        id,
        "song $id",
        artist = artist,
        album = null,
        durationSeconds = null,
        thumbnailUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
    )

    private fun songs(count: Int, prefix: String = "s") = (1..count).map { song("$prefix$it") }

    private fun heard(vararg plays: Pair<String, SongPlay>) = RecentlyHeard(mapOf(*plays))

    private fun daysAgo(days: Int, skipped: Boolean = false) = SongPlay(now - days * DAY, skipped)

    private fun RadioPicked.ids() = kept.map { it.videoId }

    @Test
    fun `familiar keeps YouTube's order, rests nothing and caps at three with the seed's artist free`() {
        val batch = songs(3) + (1..5).map { song("b$it", "Busy") } + (1..6).map { song("own$it", "Seed") }
        val everythingHeard = RecentlyHeard(batch.associate { it.videoId to daysAgo(1) })

        val picked = picker.pick(
            batch,
            RadioPickAsk(RadioVariety.FAMILIAR, seedArtists = setOf("seed"), heard = everythingHeard),
        )

        assertEquals(capPerArtist(batch, setOf("seed")).kept, picked.kept)
        assertEquals(
            listOf("s1", "s2", "s3", "b1", "b2", "b3", "own1", "own2", "own3", "own4", "own5", "own6"),
            picked.ids(),
        )
        assertEquals(0, picked.rested)
    }

    private fun averageMove(variety: RadioVariety): Double {
        val batch = songs(40)
        val rounds = 200
        val moved = (1..rounds).sumOf {
            val kept = picker.pick(batch, RadioPickAsk(variety)).kept
            kept.withIndex().sumOf { (at, song) -> abs(batch.indexOf(song) - at) }
        }
        return moved.toDouble() / (rounds * batch.size)
    }

    @Test
    fun `the higher the dial, the further songs move from YouTube's order`() {
        val familiar = averageMove(RadioVariety.FAMILIAR)
        val balanced = averageMove(RadioVariety.BALANCED)
        val adventurous = averageMove(RadioVariety.ADVENTUROUS)

        assertEquals(0.0, familiar, 0.0)
        assertTrue("balanced moved songs by $balanced", balanced > 1.0)
        assertTrue("adventurous $adventurous, balanced $balanced", adventurous > balanced)
    }

    @Test
    fun `a song heard this week rests at balanced, and one heard before that is back`() {
        val picked = picker.pick(
            songs(20),
            RadioPickAsk(RadioVariety.BALANCED, heard = heard("s1" to daysAgo(6), "s2" to daysAgo(8))),
        )

        assertFalse("s1" in picked.ids())
        assertTrue("s2" in picked.ids())
        assertEquals(1, picked.rested)
    }

    @Test
    fun `adventurous rests a song for a month`() {
        val picked = picker.pick(
            songs(20),
            RadioPickAsk(RadioVariety.ADVENTUROUS, heard = heard("s1" to daysAgo(29), "s2" to daysAgo(31))),
        )

        assertFalse("s1" in picked.ids())
        assertTrue("s2" in picked.ids())
    }

    @Test
    fun `a song skipped early rests longer than one heard through`() {
        val picked = picker.pick(
            songs(20),
            RadioPickAsk(
                RadioVariety.BALANCED,
                heard = heard("s1" to daysAgo(10, skipped = true), "s2" to daysAgo(10), "s3" to daysAgo(15, true)),
            ),
        )

        assertFalse("skipped ten days ago", "s1" in picked.ids())
        assertTrue("heard ten days ago", "s2" in picked.ids())
        assertTrue("skipped fifteen days ago", "s3" in picked.ids())
        assertEquals(1, picked.restedAfterSkip)
    }

    @Test
    fun `it never starves, putting back what was heard longest ago and skipped songs last`() {
        val batch = songs(12)
        val plays = batch.mapIndexed { i, song -> song.videoId to SongPlay(now - (i + 1) * HOUR, skipped = i == 11) }

        val picked = picker.pick(batch, RadioPickAsk(RadioVariety.BALANCED, heard = RecentlyHeard(plays.toMap())))

        assertEquals((11 downTo 2).map { "s$it" }, picked.ids())
        assertEquals(10, picked.putBack)
        assertEquals(2, picked.rested)
        assertEquals(1, picked.restedAfterSkip)
    }

    @Test
    fun `the caps tighten as the dial goes up, for the seed's artist too`() {
        val batch = songs(12) + (1..6).map { song("b$it", "Busy") } + (1..9).map { song("own$it", "Seed") }
        fun counts(variety: RadioVariety, ownSongs: Boolean = false) = picker.pick(
            batch,
            RadioPickAsk(variety, seedArtists = setOf("seed"), ownSongsStation = ownSongs),
        ).kept.let { kept -> kept.count { it.artist == "Busy" } to kept.count { it.artist == "Seed" } }

        assertEquals(3 to 9, counts(RadioVariety.FAMILIAR))
        assertEquals(2 to 5, counts(RadioVariety.BALANCED))
        assertEquals(1 to 2, counts(RadioVariety.ADVENTUROUS))
        assertEquals(1 to 9, counts(RadioVariety.ADVENTUROUS, ownSongs = true))
    }

    @Test
    fun `above familiar a song with several artists counts towards the first of them`() {
        val batch = songs(12) + listOf(song("x1", "Busy & One"), song("x2", "Busy & Two"), song("x3", "Busy"))

        val kept = picker.pick(batch, RadioPickAsk(RadioVariety.BALANCED)).ids()

        assertEquals(2, kept.count { it.startsWith("x") })
    }

    @Test
    fun `no artist plays twice in a row, nor straight after the song before the batch`() {
        val batch = listOf("A", "A", "B", "B", "C", "C", "D", "D").mapIndexed { i, artist -> song("s$i", artist) }

        repeat(50) {
            val artists = picker.pick(batch, RadioPickAsk(RadioVariety.BALANCED, afterArtist = "A")).kept
                .map { it.artist }

            assertEquals(8, artists.size)
            (listOf("A") + artists).zipWithNext().forEach { (a, b) -> assertTrue("$artists", a != b) }
        }
    }

    @Test
    fun `a song's radio opens with that song even if it was just heard`() {
        val batch = songs(20) + song("seed", "Seed")

        val picked = picker.pick(
            batch,
            RadioPickAsk(RadioVariety.ADVENTUROUS, heard = heard("seed" to daysAgo(0)), opensWith = listOf("seed")),
        )

        assertEquals("seed", picked.ids().first())
    }

    @Test
    fun `a radio not started from a song opens with a fresh song by the seed's artist`() {
        val batch = songs(12) + (1..4).map { song("own$it", "Seed & Friend") }
        val ask = RadioPickAsk(
            RadioVariety.BALANCED,
            seedArtists = setOf("seed"),
            heard = heard("own1" to daysAgo(1), "own2" to daysAgo(1)),
            opensWithSeedArtist = true,
        )

        val openers = (1..60).map { picker.pick(batch, ask) }

        assertEquals(setOf("own3", "own4"), openers.map { it.ids().first() }.toSet())
        assertEquals(setOf(RadioOpener.SEED_ARTIST), openers.map { it.opener }.toSet())
        assertTrue("no song twice", openers.all { it.ids().distinct() == it.ids() })
    }

    @Test
    fun `with nothing fresh by the seed's artist it opens with whatever is first, and says so`() {
        val batch = songs(12) + song("own1", "Seed")

        val picked = picker.pick(
            batch,
            RadioPickAsk(
                RadioVariety.BALANCED,
                seedArtists = setOf("seed"),
                heard = heard("own1" to daysAgo(1)),
                opensWithSeedArtist = true,
            ),
        )

        assertEquals(12, picked.kept.size)
        assertFalse("own1" in picked.ids())
        assertEquals(RadioOpener.FIRST_LEFT, picked.opener)
    }

    @Test
    fun `familiar opens as YouTube does even when asked for the seed's artist`() {
        val batch = songs(3) + song("own1", "Seed")

        val picked = picker.pick(
            batch,
            RadioPickAsk(RadioVariety.FAMILIAR, seedArtists = setOf("seed"), opensWithSeedArtist = true),
        )

        assertEquals(batch, picked.kept)
        assertEquals(RadioOpener.YOUTUBES_ORDER, picked.opener)
    }

    private fun version(id: String, title: String, artist: String, origin: SongOrigin = SongOrigin.Track) =
        song(id, artist).copy(title = title, origin = origin)

    @Test
    fun `one version of a song is kept, the official track first, and a cover by another artist stays`() {
        val batch = songs(12) + listOf(
            version("fast", "Mi Choza (Sped Up)", "DJ Gorro"),
            version("video", "Mi Choza (Official Video)", "DJ Gorro, Melody", SongOrigin.OfficialVideo),
            version("track", "Mi Choza", "DJ Gorro & Melody"),
            version("cover", "Mi Choza", "Somebody Else"),
        )

        val picked = picker.pick(batch, RadioPickAsk(RadioVariety.BALANCED))

        assertEquals(setOf("track", "cover"), picked.ids().filterNot { it.startsWith("s") }.toSet())
        assertEquals(2, picked.doubles)
    }

    @Test
    fun `another version of the song it opens with, or of one the station had, is left out`() {
        val batch = songs(12) + listOf(
            version("video", "Dao Dao (Official Video)", "Shamira & Barney Boy", SongOrigin.OfficialVideo),
            version("track", "Dao Dao", "Shamira"),
            version("again", "Zoom (Live)", "Shamira"),
        )

        val picked = picker.pick(
            batch,
            RadioPickAsk(
                RadioVariety.ADVENTUROUS,
                opensWith = listOf("video"),
                songsTaken = setOfNotNull(songKey("Zoom", "Shamira")),
            ),
        )

        assertEquals("video", picked.ids().first())
        assertTrue("${picked.ids()}", picked.ids().none { it == "track" || it == "again" })
        assertEquals(2, picked.doubles)
        assertEquals(RadioOpener.CHOSEN, picked.opener)
    }

    @Test
    fun `familiar keeps every version, as before`() {
        val batch = listOf(version("track", "Mi Choza", "DJ Gorro"), version("fast", "Mi Choza (Sped Up)", "DJ Gorro"))

        val ask = RadioPickAsk(RadioVariety.FAMILIAR, songsTaken = batch.songKeys())

        assertEquals(batch, picker.pick(batch, ask).kept)
    }

    private fun uploads(count: Int) = songs(count, "u").map { it.copy(origin = SongOrigin.Other("UGC")) }

    @Test
    fun `users' uploads are left out while enough other songs remain, and a song with no label stays`() {
        val batch = uploads(5) + songs(10)

        val picked = picker.pick(batch, RadioPickAsk(RadioVariety.ADVENTUROUS))

        assertEquals(songs(10).map { it.videoId }.toSet(), picked.ids().toSet())
        assertEquals(5, picked.uploadsLeftOut)
        assertEquals(0, picked.uploadsPutBack)
    }

    @Test
    fun `users' uploads come back when songs are short, after the official songs that were resting`() {
        val batch = uploads(9) + songs(6)
        val ask = RadioPickAsk(RadioVariety.BALANCED, heard = heard("s1" to daysAgo(1), "s2" to daysAgo(2)))

        val picked = picker.pick(batch, ask)

        assertEquals(listOf("s2", "s1", "u1", "u2", "u3", "u4"), picked.ids().drop(4))
        assertEquals(2, picked.putBack)
        assertEquals(5, picked.uploadsLeftOut)
        assertEquals(4, picked.uploadsPutBack)
    }

    @Test
    fun `a radio of nothing but users' uploads still plays, and a seed that is one still opens`() {
        assertEquals(3, picker.pick(uploads(3), RadioPickAsk(RadioVariety.BALANCED)).kept.size)

        val picked = picker.pick(songs(12) + uploads(2), RadioPickAsk(RadioVariety.BALANCED, opensWith = listOf("u2")))

        assertEquals("u2", picked.ids().first())
        assertFalse("u1" in picked.ids())
    }

    @Test
    fun `familiar keeps users' uploads where YouTube put them`() {
        val batch = uploads(3) + songs(12)

        assertEquals(batch, picker.pick(batch, RadioPickAsk(RadioVariety.FAMILIAR)).kept)
    }

    private companion object {
        const val HOUR = 60L * 60 * 1000
        const val DAY = 24 * HOUR
    }
}
