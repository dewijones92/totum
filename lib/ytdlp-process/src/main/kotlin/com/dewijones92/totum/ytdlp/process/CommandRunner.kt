package com.dewijones92.totum.ytdlp.process

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.OutsideProgram
import com.dewijones92.totum.common.endWithAllItStarted
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Runs the bridge script and hands back what it printed.
 *
 * A port rather than a direct `ProcessBuilder` call, so the parsing, the argument shaping and
 * the failure handling can all be tested without a Python on the machine — which is what lets
 * the pyramid have a wide base here instead of one slow live test.
 */
public fun interface CommandRunner {
    public suspend fun run(args: List<String>): String

    public fun lines(args: List<String>): Flow<String> = flow { run(args).lines().forEach { emit(it) } }

    public suspend fun warm(): String = run(listOf("warm"))
}

/**
 * The real one: `python3 totum_ytdlp.py <args…>`.
 *
 * **stdout only.** yt-dlp writes warnings and progress to stderr and the contract is one line of
 * JSON on stdout, so merging the streams would corrupt every response with whatever yt-dlp
 * happened to be muttering.
 */
public class SystemCommandRunner(
    private val python: String = System.getenv("TOTUM_PYTHON") ?: "python3",
    private val script: File = BridgeScript.onDisk(),
    private val timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
) : CommandRunner {

    override suspend fun run(args: List<String>): String = withContext(Dispatchers.IO) {
        val command = listOf(python, script.absolutePath) + args
        Diag.log("engine", "running ${command.take(COMMAND_CHARS).joinToString(" ")}")

        val ended = try {
            OutsideProgram.run(command, TimeUnit.SECONDS.toMillis(timeoutSeconds))
        } catch (e: IOException) {
            throw IllegalStateException("could not start $python — is Python 3 installed? (${e.message})", e)
        }
        check(!ended.timedOut) { "the extractor took longer than ${timeoutSeconds}s" }
        // stderr is the only thing that says WHY, and it is thrown away on success — so
        // it is worth every character of it here.
        check(ended.succeeded && ended.text.isNotBlank()) {
            "the extractor failed (${ended.how}): ${ended.errors.trim().takeLast(ERROR_CHARS)}"
        }
        ended.text
    }

    override fun lines(args: List<String>): Flow<String> = channelFlow {
        val command = listOf(python, script.absolutePath) + args
        Diag.log("engine", "streaming ${command.take(COMMAND_CHARS).joinToString(" ")}")
        val err = File.createTempFile("totum-err", ".txt")
        try {
            val process = ProcessBuilder(command).redirectError(err).start()
            val ending = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    end(process)
                }
            }
            val exit = runCatching {
                process.inputStream.bufferedReader().useLines { all -> all.forEach { send(it) } }
                process.waitFor()
            }
            ending.cancel()
            ensureActive()
            if (exit.getOrThrow() != 0) {
                val said = err.readText().trim().takeLast(ERROR_CHARS)
                error("the extractor failed (exit ${process.exitValue()}): $said")
            }
        } finally {
            err.delete()
        }
    }.flowOn(Dispatchers.IO)

    private fun end(process: Process) {
        if (!process.isAlive) return
        val started = process.endWithAllItStarted()
        Diag.log("engine", "dewidebug the stopped yt-dlp child was ended, and $started it had started")
    }

    private companion object {
        /** Long enough for a slow extraction on a bad connection, short enough not to hang a shell. */
        const val DEFAULT_TIMEOUT_SECONDS = 120L
        const val COMMAND_CHARS = 3
        const val ERROR_CHARS = 500
    }
}
