package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.polite.Politeness
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Every phone asks for the job list every 2 s. What each answer costs the Pi is counted, never timed (ADR 271). */
class HomeAnswersAskOnceTest {
    private val root = Files.createTempDirectory("home-answers").toFile()
    private val downloads = File(root, "downloads").apply { mkdirs() }
    private val scope = OwnedScope()
    private var now = 1_000_000L

    @After
    fun clean() {
        try {
            scope.shutDown()
        } finally {
            root.deleteRecursively()
        }
    }

    private fun answer(ifItFails: Boolean = false, waitMs: Long = 10_000, ask: suspend () -> Boolean) =
        KeptAnswer("a service", ifItFails, clock = { now }, keepMs = 15_000, waitMs = waitMs, ask = ask)

    @Test
    fun `a minute of two phones asking checks each service four times`() = runBlocking {
        var ai = 0
        var jellyfin = 0
        val health = HomeHealth(
            HomeHealth.Probes(
                freeBytes = { Long.MAX_VALUE },
                ai = {
                    ai++
                    HomeHealth.AiState.SIGNED_IN
                },
                jellyfin = {
                    jellyfin++
                    true
                },
            ),
            clock = { now },
        )

        repeat(30) {
            repeat(2) { health.problems(emptyList()) }
            now += 2_000
        }

        assertTrue("the AI service was asked $ai times", ai <= 4)
        assertTrue("Jellyfin was asked $jellyfin times", jellyfin <= 4)
    }

    @Test
    fun `a service that comes back is seen once the short time is up`() = runBlocking {
        var up = false
        val kept = answer { up }

        assertEquals(false, kept.now())
        up = true
        now += 14_999
        assertEquals(false, kept.now())
        now += 1
        assertEquals(true, kept.now())
    }

    @Test
    fun `a check that throws is an answer, and is not asked again by the next request`() = runBlocking {
        var asked = 0
        val kept = answer {
            asked++
            error("no route")
        }

        repeat(5) { assertEquals(false, kept.now()) }

        assertEquals(1, asked)
    }

    @Test
    fun `a check that hangs is an answer, and is not asked again by the next request`() = runBlocking {
        var asked = 0
        val kept = answer(waitMs = 20) {
            asked++
            awaitCancellation()
        }

        repeat(5) { assertEquals(false, kept.now()) }

        assertEquals(1, asked)
    }

    @Test
    fun `while one request waits for a slow check the others get the answer before`() = runBlocking {
        val slow = CompletableDeferred<Boolean>()
        val started = CompletableDeferred<Unit>()
        var asked = 0
        val kept = answer {
            asked++
            if (asked == 1) {
                true
            } else {
                started.complete(Unit)
                slow.await()
            }
        }
        assertEquals(true, kept.now())
        now += 20_000

        val waiting = async { kept.now() }
        started.await()
        repeat(3) { assertEquals(true, kept.now()) }
        slow.complete(false)

        assertEquals(false, waiting.await())
        assertEquals(false, kept.now())
        assertEquals(2, asked)
    }

    @Test
    fun `a clock set back does not keep an old answer`() = runBlocking {
        var asked = 0
        val kept = answer {
            asked++
            true
        }

        kept.now()
        now -= 3_600_000
        kept.now()

        assertEquals(2, asked)
    }

    private fun film(id: Int) = PlayableItem(
        MediaItem(
            MediaItemId("torrent:$id:1"),
            SourceId("torrent"),
            "A made up film $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://totum.home/ts/stream/$id.mkv"),
        ),
        PlayHandle.Podcast(),
    )

    @Test
    fun `an answer sizes each finished file once, and hashes its path once ever`() = runBlocking {
        val data = File(root, "data")
        val seeded = JsonDownloadStore(File(data, "downloads.json"))
        repeat(FILMS) { id ->
            val file = File(downloads, "$id.mkv").apply { writeText("film $id") }
            seeded.put(film(id), DownloadState.Downloaded(file.path), audioOnly = false)
        }
        var sized = 0
        var hashed = 0
        val files = FinishedFiles(
            sizeOf = {
                sized++
                it.length()
            },
            keyOf = {
                hashed++
                JellyfinHolds.fileKeyOf(it)
            },
        )
        val home = HomeDownloads(
            data,
            downloads,
            scope,
            freeFloorBytes = 0,
            polite = Politeness(),
            finished = files,
        )

        val answers = List(10) { home.jobs().jobs }

        assertEquals(FILMS * 10, sized)
        assertEquals(FILMS, hashed)
        answers.forEach { assertEquals(answers.first(), it) }
        val first = answers.first().first { it.id == "torrent:0:1" }
        assertEquals(JellyfinHolds.fileKeyOf(File(downloads, "0.mkv").path), first.fileKey)
        assertEquals("film 0".length.toLong(), first.bytes)
    }

    @Test
    fun `a file that goes, moves or is replaced loses its kept key`() {
        val hashed = mutableListOf<String>()
        val files = FinishedFiles(keyOf = { path -> "key${hashed.size}".also { hashed += path } })
        val film = File(downloads, "film.mkv").apply { writeText("film") }

        val first = files.look(film.path)
        assertEquals(first.key, files.look(film.path).key)
        film.writeText("a longer film")
        val replaced = files.look(film.path)
        assertEquals("key1", replaced.key)
        assertEquals("a longer film".length.toLong(), replaced.bytes)

        film.delete()
        assertEquals(0L, files.look(film.path).bytes)
        film.writeText("a longer film")
        assertEquals("key3", files.look(film.path).key)

        files.keepOnly(emptySet())
        assertEquals("key4", files.look(film.path).key)
    }

    private companion object {
        const val FILMS = 50
    }
}
