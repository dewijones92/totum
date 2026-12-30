package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.StatedLoudness
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SongLoudness
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.player.PlayableFormat
import com.dewijones92.totum.innertube.player.PlayerResult
import com.dewijones92.totum.innertube.player.StreamingData
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class EveryRouteSaysHowLoudItIsTest {

    private val url = HttpUrl.of("https://www.youtube.com/watch?v=$ID")
    private val stated = listOf(StatedLoudness(-20.0, -6.0))

    private class Heard : SongLoudness {
        val learned = mutableListOf<Pair<String, List<StatedLoudness>>>()

        override fun of(id: MediaItemId): Double? = null

        override fun learned(videoId: String, stated: List<StatedLoudness>, from: String) {
            learned += videoId to stated
        }
    }

    @Test
    fun `yt-dlp's answer is noted`() = runTest {
        val heard = Heard()
        val engine = FakeYtDlpEngine()
        engine.registerMedia(url, FakeYtDlpEngine.sampleMetadata(id = ID).copy(loudness = stated))

        VideoResolver(engine, SkipSegmentSource { emptyList() }, songLoudness = heard).resolve(url, SourceId("s"))

        assertEquals(listOf(ID to stated), heard.learned)
    }

    @Test
    fun `the account's answer is noted`() = runTest {
        val heard = Heard()
        val stream = HttpUrl.of("https://x.test/a")
        val format = PlayableFormat(18, "video/mp4; codecs=\"avc1, mp4a\"", 360, 1_000, stream)
        val answer = PlayerResult.Success(StreamingData(listOf(format)), loudness = stated)
        val account = object : PlayerStreams {
            override suspend fun playerFor(videoId: String) = answer
            override suspend fun signedInFor(videoId: String, describe: Boolean) = answer
        }

        VideoResolver(
            FakeYtDlpEngine(),
            SkipSegmentSource { emptyList() },
            playerStreams = account,
            songLoudness = heard,
        ).resolve(url, SourceId("s"))

        assertEquals(listOf(ID to stated), heard.learned)
    }

    private companion object {
        const val ID = "aaaaaaaaaaa"
    }
}
