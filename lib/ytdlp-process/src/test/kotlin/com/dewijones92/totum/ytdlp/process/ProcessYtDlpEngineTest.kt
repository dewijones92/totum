package com.dewijones92.totum.ytdlp.process

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.OfferedFormats
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.VideoSearchResult
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The desktop engine, without needing a Python on the machine.
 *
 * It is a thin shell around the shared bridge parser, so what is actually worth asserting is the
 * shell: the arguments it builds, and what it does when the process cannot be run at all — which
 * is the failure a user meets on a fresh machine and the one worth handling well.
 */
class ProcessYtDlpEngineTest {

    private val asked = mutableListOf<List<String>>()

    private fun engine(reply: (List<String>) -> String) = ProcessYtDlpEngine(
        CommandRunner { args ->
            asked += args
            reply(args)
        },
    )

    @Test
    fun `extract asks the bridge for that url and parses the answer`() = runTest {
        val result = engine { EXTRACTION }.extract(HttpUrl.of(URL))

        assertEquals(listOf(listOf("extract", URL)), asked)
        assertEquals("Me at the zoo", (result as ExtractionResult.Success).metadata.title)
    }

    @Test
    fun `the bridge's own failures come back as values, not exceptions`() = runTest {
        val result = engine { """{"ok": false, "kind": "extractor", "detail": "Video unavailable"}""" }
            .extract(HttpUrl.of(URL))

        assertEquals("Video unavailable", (result as ExtractionResult.Failure.Extractor).detail)
    }

    @Test
    fun `an unsupported url is told apart from a broken one`() = runTest {
        val result = engine { """{"ok": false, "kind": "unsupported", "detail": "no extractor"}""" }
            .extract(HttpUrl.of(URL))

        assertTrue(result is ExtractionResult.Failure.UnsupportedUrl)
    }

    @Test
    fun `a missing python is a failure to report, not a crash`() = runTest {
        // The commonest first-run problem by a distance. It must reach the user as a message.
        val result = engine { error("python3: command not found") }.extract(HttpUrl.of(URL))

        assertTrue(result is ExtractionResult.Failure.Network)
    }

    @Test
    fun `search passes the limit through and parses the entries`() = runTest {
        val result = engine { SEARCH }.searchVideos("jazz live stream", maxResults = 2)

        assertEquals(listOf(listOf("search", "jazz live stream", "2")), asked)
        assertEquals(listOf("First", "Second"), (result as VideoSearchResult.Success).entries.map { it.title })
    }

    @Test
    fun `a search that cannot be run fails rather than reporting no results`() = runTest {
        // "Nothing found" and "the extractor is not installed" must never look the same.
        val result = engine { error("boom") }.searchVideos("jazz", maxResults = 5)

        assertTrue(result is VideoSearchResult.Failure)
    }

    @Test
    fun `versions asks for versions`() = runTest {
        val versions = engine { """{"yt_dlp": "2026.07.04", "python": "3.12.3"}""" }.versions()

        assertEquals(listOf(listOf("versions")), asked)
        assertEquals("2026.07.04", versions.ytDlp)
    }

    @Test
    fun `n and signatures are solved by the bridge, with the challenges as JSON`() = runTest {
        val e = engine { """{"ok": true, "solved": {"a\"b": "x"}}""" }
        assertEquals(mapOf("a\"b" to "x"), e.solveN(listOf("a\"b"), "player.js"))
        e.solveSignatures(listOf("s"), "player.js")
        assertEquals(listOf("solve_n", "[\"a\\\"b\"]", "player.js"), asked[0])
        assertEquals(listOf("solve_sig", "[\"s\"]", "player.js"), asked[1])
    }

    @Test
    fun `a download streams its progress and ends with the file`() = runTest {
        val lines = mutableListOf<List<String>>()
        val e = ProcessYtDlpEngine(
            object : CommandRunner {
                override suspend fun run(args: List<String>) = error("not used")
                override fun lines(args: List<String>) = flowOf(
                    "PROGRESS [100, 1000, 9]",
                    "PROGRESS [1000, 1000, 0]",
                    """{"ok": true, "filepath": "/d/x.mkv"}""",
                ).also { lines += args }
            },
        )
        val events = e.download(DownloadRequest(HttpUrl.of(URL), File("/d"), formatId = "bv*+ba/b")).toList()
        assertEquals(listOf("download", URL, "/d", "bv*+ba/b", "", ""), lines.single())
        assertEquals(DownloadEvent.Progress(100, 1000, 9), events[1])
        assertEquals(DownloadEvent.Completed(File("/d/x.mkv")), events.last())
    }

    @Test
    fun `what was picked is told before its bytes`() = runTest {
        val e = ProcessYtDlpEngine(
            object : CommandRunner {
                override suspend fun run(args: List<String>) = error("not used")
                override fun lines(args: List<String>) = flowOf(
                    """CHOSEN {"id": "251", "carries": "sound", "offered": {"sound": 2, "film": 1, "picture": 9}}""",
                    "PROGRESS [100, 1000, 9]",
                    """{"ok": true, "filepath": "/d/x.webm"}""",
                )
            },
        )
        val events = e.download(DownloadRequest(HttpUrl.of(URL), File("/d"), formatId = "ba")).toList()

        val chosen = DownloadEvent.Chosen(FetchedFormat(Carries.SOUND, "251"), OfferedFormats(2, 1, 9))
        assertEquals(listOf(chosen, DownloadEvent.Progress(100, 1000, 9)), events.subList(1, 3))
    }

    @Test
    fun `a refused download says why, so another route can be tried`() = runTest {
        val e = ProcessYtDlpEngine(
            object : CommandRunner {
                override suspend fun run(args: List<String>) = error("not used")
                override fun lines(args: List<String>) =
                    flowOf("""{"ok": false, "kind": "extractor", "detail": "Sign in to confirm you're not a bot"}""")
            },
        )
        val last = e.download(DownloadRequest(HttpUrl.of(URL), File("/d"))).toList().last()
        assertTrue(last.toString(), (last as DownloadEvent.Failed).reason.toString().contains("not a bot"))
    }

    @Test
    fun `the bridge script is packaged, or nothing here can ever work`() {
        // Guards the Gradle copy that keeps ONE python file for both engines: if the copy task
        // is ever removed the jar still builds, and every command fails at runtime instead.
        val script = ProcessYtDlpEngineTest::class.java.classLoader.getResource(BridgeScript.NAME)

        assertTrue("${BridgeScript.NAME} is not on the classpath", script != null)
    }

    @Test
    fun `the packaged script is the one the app runs`() {
        val packaged = ProcessYtDlpEngineTest::class.java.classLoader
            .getResourceAsStream(BridgeScript.NAME)!!.bufferedReader().readText()

        assertTrue("it must carry the command-line entry point", packaged.contains("""if __name__ == "__main__":"""))
        assertTrue("and the android player-client fallback the phone needs", packaged.contains("PLAYER_CLIENTS"))
    }

    private companion object {
        const val URL = "https://www.youtube.com/watch?v=jNQXAC9IVRw"

        val EXTRACTION = """
            {"ok": true, "info": {"id": "jNQXAC9IVRw", "title": "Me at the zoo", "uploader": "jawed",
             "duration": 19, "formats": [
               {"format_id": "140", "ext": "m4a", "vcodec": "none", "acodec": "mp4a.40.2",
                "url": "https://cdn.test/audio", "filesize": 300000}]}}
        """.trimIndent()

        val SEARCH = """
            {"ok": true, "entries": [
              {"id": "a", "title": "First", "url": "https://www.youtube.com/watch?v=a"},
              {"id": "b", "title": "Second", "url": "https://www.youtube.com/watch?v=b"}]}
        """.trimIndent()
    }
}
