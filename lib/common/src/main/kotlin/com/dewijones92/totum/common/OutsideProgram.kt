package com.dewijones92.totum.common

import java.io.File
import java.io.IOException
import java.lang.reflect.Method
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.stream.Stream
import kotlin.concurrent.thread

/** Without an [exitCode] it was ended, and [how] says why. */
public class ProgramEnd(
    public val exitCode: Int?,
    public val timedOut: Boolean,
    public val how: String,
    public val output: ByteArray,
    public val errors: String,
) {
    public val succeeded: Boolean get() = exitCode == 0
    public val text: String get() = output.toString(Charsets.UTF_8)
}

public object OutsideProgram {

    /**
     * What it says goes to files. Reading a pipe to its end comes before any limit, and a child it leaves behind can
     * hold that pipe open for ever.
     */
    @Throws(IOException::class)
    public fun run(
        command: List<String>,
        limitMs: Long,
        directory: File? = null,
        input: String? = null,
        errorsInOutput: Boolean = false,
        mostBytes: Long = MOST_BYTES,
    ): ProgramEnd {
        val out = Files.createTempFile("totum-out", null).toFile()
        val err = Files.createTempFile("totum-err", null).toFile()
        try {
            val process = ProcessBuilder(command)
                .directory(directory)
                .redirectErrorStream(errorsInOutput)
                .redirectOutput(out)
                .apply { if (!errorsInOutput) redirectError(err) }
                .start()
            try {
                if (input != null) feed(process, input)
                val finished = finishes(process, limitMs) { out.length() + err.length() <= mostBytes }
                val tooMuch = out.length() + err.length() > mostBytes
                val how = when {
                    tooMuch -> "ended, it had said more than $mostBytes bytes"
                    finished -> "exit ${process.exitValue()}"
                    else -> "ended after ${limitMs}ms"
                }
                if (!finished) giveUp(process, command, how)
                if (tooMuch) {
                    val said = if (errorsInOutput) how.toByteArray() else ByteArray(0)
                    return ProgramEnd(null, timedOut = false, how, said, how)
                }
                val exitCode = if (finished) process.exitValue() else null
                return ProgramEnd(exitCode, timedOut = !finished, how, out.readBytes(), err.readText())
            } finally {
                process.endWithAllItStarted()
            }
        } finally {
            out.delete()
            err.delete()
        }
    }

    private fun finishes(process: Process, limitMs: Long, saysLittle: () -> Boolean): Boolean {
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(limitMs)
        do {
            val left = (until - System.nanoTime()).coerceIn(0, LOOK_EVERY_NS)
            if (process.waitFor(left, TimeUnit.NANOSECONDS)) return true
        } while (System.nanoTime() < until && saysLittle())
        return false
    }

    private fun feed(process: Process, input: String) {
        thread(name = "program-input", isDaemon = true) {
            runCatching { process.outputStream.use { it.write(input.toByteArray(Charsets.UTF_8)) } }
        }
    }

    /** Never says the arguments: an address among them can hold its key. */
    private fun giveUp(process: Process, command: List<String>, how: String) {
        val children = process.endWithAllItStarted()
        val name = command.first().substringAfterLast('/')
        Diag.warn("program", "dewidebug $name: $how, with $children program(s) it had started")
    }

    private const val MOST_BYTES = 32L * 1024 * 1024
    private const val LOOK_EVERY_NS = 100_000_000L
}

/** Ends nothing when it has ended by itself. Says how many it had started were ended with it. */
public fun Process.endWithAllItStarted(): Int {
    if (!isAlive) return 0
    val started = startedBy(this)
    destroyForcibly()
    started.forEach { runCatching { END_HANDLE?.invoke(it) } }
    return started.size
}

private fun startedBy(process: Process): List<Any> = runCatching {
    (DESCENDANTS?.invoke(process) as? Stream<*>)?.toArray()?.filterNotNull()
}.getOrNull().orEmpty()

// By name, as ProcessHandle is no part of Android's API: there the program is ended alone.
private val DESCENDANTS: Method? = runCatching { Process::class.java.getMethod("descendants") }.getOrNull()
private val END_HANDLE: Method? =
    runCatching { Class.forName("java.lang.ProcessHandle").getMethod("destroyForcibly") }.getOrNull()
