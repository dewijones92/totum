package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

/** The parts of a made-up song, as the page lists them. */
class KaraokeTracksTest {

    private val from = HttpUrl.of("https://songs.example/sing/songs/r7/tin-boat.json")

    private fun piece(name: String, start: Int, samples: Int) =
        """{"address":"audio/$name.mp3","bytes":9,"from":$start,"samples":$samples}"""

    private fun track(
        content: String,
        vararg pieces: String = arrayOf(piece("$content.0", 0, 600), piece("$content.1", 500, 500)),
        speed: String = "normal",
        samples: Int = 1_000,
    ) = """{"content":"$content","speed":"$speed","key":"original","type":"audio/mpeg","seconds":1,"samples":$samples,
        "sampleRate":8000,"channels":${if (content == "piano") 2 else 1},"cutAtStart":1105,"new":1,
        "pieces":[${pieces.joinToString()}]}"""

    private fun read(vararg tracks: String) =
        KaraokeFormat.tracks("""{"format":1,"tracks":[${tracks.joinToString()}]}""", from)

    @Test
    fun `the parts are read with their pieces, and other speeds and unknown parts are passed over`() {
        val song = read(track("voice"), track("piano"), track("piano", speed = "slow"), track("drums")).orNull()!!

        assertEquals(setOf(SongPart.VOICE, SongPart.PIANO), song.parts)
        assertEquals(8_000 to 1_000, song.sampleRate to song.samples)
        val piano = song.tracks.single { it.part == SongPart.PIANO }
        assertEquals(2 to 1_105, piano.channels to piano.cutAtStart)
        assertEquals(
            listOf(
                TrackPiece(HttpUrl.of("https://songs.example/sing/songs/r7/audio/piano.0.mp3"), 0, 600),
                TrackPiece(HttpUrl.of("https://songs.example/sing/songs/r7/audio/piano.1.mp3"), 500, 500),
            ),
            piano.pieces,
        )
    }

    @Test
    fun `parts that do not fit together are refused as a whole`() {
        val refused = KaraokeAnswer.No(KaraokeProblem.NOT_UNDERSTOOD)
        val piano = track("piano")

        assertEquals("another length", refused, read(piano, track("voice", piece("v", 0, 900), samples = 900)))
        assertEquals("a gap", refused, read(piano, track("voice", piece("v", 0, 400), piece("w", 500, 500))))
        assertEquals("the end is missing", refused, read(piano, track("voice", piece("v", 0, 900))))
        assertEquals("the start is missing", refused, read(piano, track("voice", piece("v", 100, 900))))
        assertEquals("no pieces", refused, read(piano, track("voice", *emptyArray())))
        assertEquals("no piano", refused, read(track("voice")))
        assertEquals("twice the same", refused, read(piano, piano))
        val elsewhere = """{"address":"https://elsewhere.example/v.mp3","bytes":9,"from":0,"samples":1000}"""
        assertEquals("on another host", refused, read(piano, track("voice", elsewhere)))
    }

    @Test
    fun `a song without parts says that it has none`() {
        assertEquals(KaraokeAnswer.No(KaraokeProblem.NO_FILE_FOR_THIS), read())
        assertEquals(KaraokeAnswer.No(KaraokeProblem.NO_FILE_FOR_THIS), KaraokeFormat.tracks("""{"format":1}""", from))
    }
}
