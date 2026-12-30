package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.speakers.SystemShell
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

class AStuckProgramHoldsNothingUpTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var stuck: String

    @Before
    fun writeTheStuckProgram() {
        stuck = folder.newFile("stuck").apply {
            writeText("#!/bin/sh\necho begun\nexec sleep 60\n")
            setExecutable(true)
        }.path
    }

    private fun <T> soon(what: () -> T): T {
        val started = System.nanoTime()
        return what().also {
            val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            assertTrue("it took $tookMs ms", tookMs < 15_000)
        }
    }

    @Test
    fun `an ffprobe that never answers gives no length at its limit`() {
        val sound = ProcessedSound(ffprobe = stuck, probeLimitMs = 700, weights = { null })

        assertNull(soon { sound.durationUs("http://media.example/a.mp3") })
    }

    @Test
    fun `an ffmpeg that never answers gives no silent frame at its limit`() {
        val sound = ProcessedSound(ffmpeg = stuck, probeLimitMs = 700, weights = { null })

        assertNull(soon { sound.silentAacFrame() })
    }

    @Test
    fun `a stuck claude is timed out with what it had said, and what it had started ends too`() {
        val result = soon { runProcess(listOf("/bin/sh", "-c", "sleep 60 & echo $!; wait"), 700, input = "a question") }

        assertTrue(result.timedOut)
        assertEquals(-1, result.exitCode)
        val child = ProcessHandle.of(result.stdout.trim().toLong())
        child.ifPresent { it.onExit().get(10, TimeUnit.SECONDS) }
    }

    @Test
    fun `without a question its input is at its end`() {
        assertEquals(ProcessResult(0, "", "", false), soon { runProcess(listOf("cat"), 60_000) })
    }

    @Test
    fun `a stuck command for a speaker is a failure that says so`() {
        val said = soon { runBlocking { SystemShell(timeoutSeconds = 1).runKeepingFailure(listOf(stuck)) } }

        assertNull(said.out)
        assertEquals("timed out after 1s", said.failure)
    }
}
