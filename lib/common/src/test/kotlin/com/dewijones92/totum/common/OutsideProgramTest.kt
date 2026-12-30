package com.dewijones92.totum.common

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class OutsideProgramTest {

    @Before
    fun forgetTheTrail() = Breadcrumbs.clear()

    @After
    fun leaveNoTrail() = Breadcrumbs.clear()

    private fun shell(script: String) = listOf("/bin/sh", "-c", script)

    private fun <T> soon(what: () -> T): T {
        val started = System.nanoTime()
        return what().also {
            val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            assertTrue("it took $tookMs ms", tookMs < SOON_MS)
        }
    }

    private fun isRunning(pid: Long): Boolean = ProcessHandle.of(pid).map { it.isAlive }.orElse(false)

    private fun waitUntil(what: String, isSo: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(SOON_MS)
        while (!isSo()) {
            assertTrue(what, System.nanoTime() < until)
            Thread.sleep(20)
        }
    }

    @Test
    fun `what it says, what goes wrong and how it ended are kept apart`() {
        val ended = OutsideProgram.run(shell("echo said; echo wrong >&2; exit 3"), LONG_MS)

        assertEquals("said\n", ended.text)
        assertEquals("wrong\n", ended.errors)
        assertEquals(3, ended.exitCode)
        assertEquals("exit 3", ended.how)
        assertFalse(ended.succeeded || ended.timedOut)
    }

    @Test
    fun `errors can be asked for in between what it says`() {
        val ended = OutsideProgram.run(shell("echo one; echo two >&2; echo three"), LONG_MS, errorsInOutput = true)

        assertEquals("one\ntwo\nthree\n", ended.text)
        assertEquals("", ended.errors)
    }

    @Test
    fun `a program that never answers is ended at the limit, and what it had said is kept`() {
        val ended = soon { OutsideProgram.run(shell("echo begun; exec sleep $LONG_S"), SHORT_MS) }

        assertTrue(ended.timedOut)
        assertNull(ended.exitCode)
        assertEquals("begun\n", ended.text)
    }

    @Test
    fun `what a stopped program had started is ended with it`() {
        val ended = soon { OutsideProgram.run(shell("echo $$; sleep $LONG_S & echo $!; wait"), SHORT_MS) }

        val pids = ended.text.lines().filter { it.isNotBlank() }.map { it.toLong() }
        assertEquals(2, pids.size)
        waitUntil("still running: ${pids.filter(::isRunning)}") { pids.none(::isRunning) }
    }

    @Test
    fun `a child that holds the output open holds nobody up, and is left alone when its parent ended by itself`() {
        val ended = soon { OutsideProgram.run(shell("sleep $LONG_S & echo $!"), LONG_MS) }

        val child = ended.text.trim().toLong()
        assertEquals(0, ended.exitCode)
        assertTrue("a service it started must go on", isRunning(child))
        ProcessHandle.of(child).ifPresent { it.destroyForcibly() }
    }

    @Test
    fun `a program that goes on talking is ended before it fills the disk`() {
        val ended = soon {
            OutsideProgram.run(shell("while :; do echo again and again; done"), LONG_MS, mostBytes = 10_000)
        }

        assertNull(ended.exitCode)
        assertFalse("it was not the time", ended.timedOut)
        assertTrue(ended.errors, "more than 10000 bytes" in ended.errors)
        assertEquals("", ended.text)
    }

    @Test
    fun `it can be fed, and one that does not listen is still ended at the limit`() {
        assertEquals("fed", OutsideProgram.run(listOf("cat"), LONG_MS, input = "fed").text)

        val deaf = soon { OutsideProgram.run(shell("exec sleep $LONG_S"), SHORT_MS, input = "x".repeat(1_000_000)) }
        assertTrue(deaf.timedOut)
    }

    @Test
    fun `no file is left behind, whether it ended, was ended or its caller was stopped`() {
        assumeTrue("needs /proc", File("/proc/self/fd").isDirectory)
        val where = "readlink /proc/$$/fd/1; readlink /proc/$$/fd/2"

        val whole = OutsideProgram.run(shell(where), LONG_MS).text.lines()
        val stopped = OutsideProgram.run(shell("$where; exec sleep $LONG_S"), SHORT_MS).text.lines()

        val files = (whole + stopped).filter { it.isNotBlank() }.map(::File)
        assertEquals(4, files.size)
        assertEquals(emptyList<File>(), files.filter { it.exists() })
    }

    @Test
    fun `a caller that is stopped ends the program and leaves no file`() {
        assumeTrue("needs /proc", File("/proc/self/fd").isDirectory)
        val note = File.createTempFile("note", null)
        val script = "echo $$ > ${note.path}; readlink /proc/$$/fd/1 >> ${note.path}; exec sleep $LONG_S"
        val caller = thread { runCatching { OutsideProgram.run(shell(script), LONG_MS) } }
        waitUntil("it never began") { note.readLines().size == 2 }
        val (pid, file) = note.readLines()

        caller.interrupt()

        waitUntil("still running") { !isRunning(pid.toLong()) }
        waitUntil("still there: $file") { !File(file).exists() }
        note.delete()
    }

    @Test
    fun `the log names the program that was ended, and never what it was given`() {
        OutsideProgram.run(shell("exec sleep $LONG_S # https://media.example/a?key=hidden"), SHORT_MS)

        val said = Breadcrumbs.snapshot().single { it.tag == "program" }.message
        assertTrue(said, "sh: ended after ${SHORT_MS}ms" in said)
        assertFalse(said, "hidden" in said || "example" in said)
    }

    @Test
    fun `a program that is not there says so`() {
        assertTrue(
            runCatching { OutsideProgram.run(listOf("/not/here"), LONG_MS) }.exceptionOrNull() is IOException,
        )
    }

    private companion object {
        const val SHORT_MS = 700L
        const val SOON_MS = 15_000L
        const val LONG_S = 60
        const val LONG_MS = 60_000L
    }
}
