package com.dewijones92.totum.ytdlp.rescue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RescueWatchingEngineTest {

    private class Failing(private val detail: String) : YtDlpEngine by FakeYtDlpEngine() {
        var extractions = 0

        override suspend fun extract(url: HttpUrl): ExtractionResult {
            extractions++
            return ExtractionResult.Failure.Extractor(detail)
        }
    }

    private fun video(id: String) = HttpUrl.parse("https://www.youtube.com/watch?v=$id")!!

    @Test
    fun `every adapter is watched the same way, and the answer passes through untouched`() = runBlocking {
        val ledger = InMemoryRescueLedger()
        var asked = 0
        val inner = Failing("ERROR: Requested format is not available")
        val engine = RescueWatchingEngine(inner, RescueWatch(ledger, "the system yt-dlp", { asked++ }))

        val answers = listOf("aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc").map { engine.extract(video(it)) }

        assertEquals(3, inner.extractions)
        assertEquals(3, answers.count { it is ExtractionResult.Failure.Extractor })
        assertNotNull(ledger.rescueWanted())
        assertEquals(1, asked)
    }

    @Test
    fun `a machine's own yt-dlp is watched too, and a tripped watch changes no answer`() = runBlocking {
        val engine = RescueWatchingEngine.forSystemYtDlp(Failing("ERROR: Requested format is not available"))

        val answers = listOf(
            "aaaaaaaaaaa",
            "bbbbbbbbbbb",
            "ccccccccccc",
            "ddddddddddd"
        ).map { engine.extract(video(it)) }

        assertEquals(
            4,
            answers.count { it == ExtractionResult.Failure.Extractor("ERROR: Requested format is not available") }
        )
    }

    @Test
    fun `an ordinary failure on one video wants nothing`() = runBlocking {
        val ledger = InMemoryRescueLedger()
        val engine = RescueWatchingEngine(Failing("Video unavailable"), RescueWatch(ledger, "x", {}))

        engine.extract(video("aaaaaaaaaaa"))

        assertNull(ledger.rescueWanted())
    }
}
