package com.dewijones92.totum.data.update

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.ContentRange
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.download.downloadFailedBy
import com.dewijones92.totum.data.download.dropPartialDownload
import com.dewijones92.totum.data.download.partialDownload
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.DigestInputStream
import java.security.MessageDigest

public fun interface UpdateDownload {
    public fun download(release: Release, item: PlayableItem, target: File): Flow<DownloadState>
}

/** What an update to [version] fetches, of the [whole] file. */
public data class UpdateSize(val version: AppVersion, val toFetch: Long, val whole: Long)

/**
 * Fetches only what is new in a release and takes the rest from the installed APK, which it only reads (ADR 348).
 *
 * The file it makes has to be the released one, byte for byte: its SHA-256 is compared with the one that GitHub gives
 * with the release. In any doubt it is fetched [whole], as before. A connection that breaks and a server that is busy
 * are no doubt: what is there stays, and the next attempt goes on from it.
 */
public class SmallerUpdate(
    private val client: OkHttpClient,
    private val installed: () -> File,
    private val whole: DownloadStrategy,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : UpdateDownload {

    private class Looked(val release: Release, val plan: UpdatePlan?, val whyWhole: String?)

    /** Pieces cannot give this file, so the whole one is fetched. */
    private class NotInPieces(why: String, cause: IOException?) : IOException(why, cause)

    @Volatile private var looked: Looked? = null

    /** Attempts in a row at [triedLast] that did not add a byte to what was here. */
    @Volatile private var broughtNothing = 0

    @Volatile private var triedLast: Release? = null

    /** Null when the whole file is fetched. */
    public suspend fun sizeOf(release: Release): UpdateSize? = withContext(io) {
        try {
            val plan = look(release).plan ?: return@withContext null
            UpdateSize(release.version, plan.toFetch, plan.size)
        } catch (e: IOException) {
            Diag.log(TAG, "dewidebug how much of v${release.version} is new could not be asked: $e")
            null
        }
    }

    override fun download(release: Release, item: PlayableItem, target: File): Flow<DownloadState> = flow {
        val built = target.inPieces()
        val before = built.length()
        if (triedLast != release) broughtNothing = 0
        triedLast = release
        val why = try {
            putTogether(release, target, built)
            broughtNothing = 0
            null
        } catch (e: NotInPieces) {
            built.delete()
            looked = Looked(release, null, e.message)
            e.message.orEmpty()
        } catch (e: IOException) {
            broughtNothing = if (built.length() > before) 0 else broughtNothing + 1
            if (broughtNothing < ATTEMPTS_WITHOUT_A_BYTE) {
                Diag.warn(TAG, "dewidebug v${release.version} stopped with ${built.length()}B put together, kept: $e")
                emit(downloadFailedBy(e))
                return@flow
            }
            "no piece of it came, $broughtNothing times in a row: $e"
        }
        if (why != null) {
            Diag.log(TAG, "dewidebug v${release.version} is fetched whole (${release.apk?.sizeBytes}B): $why")
            // When that brings nothing either it was the connection, so the pieces get their two attempts again.
            broughtNothing = 0
            whole.download(item, target, audioOnly = false).collect { step ->
                if (step !is DownloadState.Failed) goOnWhole(release, built, why)
                emit(step)
            }
        }
    }.flowOn(io)

    /** Only once the whole file comes are the pieces of no use: without any connection they stay. */
    private fun goOnWhole(release: Release, built: File, why: String) {
        if (looked?.release == release && looked?.plan == null) return
        built.delete()
        looked = Looked(release, null, why)
    }

    private fun look(release: Release): Looked {
        looked?.takeIf { it.release == release }?.let { return it }
        val now = try {
            Looked(release, plan(release), null)
        } catch (e: NotInPieces) {
            Looked(release, null, e.message)
        }
        val found = now.plan?.let { ": ${it.toFetch}B of ${it.size}B are new, in ${it.requests} requests" }
            ?: " cannot come in pieces: ${now.whyWhole}"
        Diag.log(TAG, "dewidebug v${release.version}$found")
        return now.also { looked = it }
    }

    private fun plan(release: Release): UpdatePlan {
        val apk = release.apk ?: notInPieces("the release has no APK")
        val size = apk.sizeBytes ?: notInPieces("the release does not say how big it is")
        apk.sha256 ?: notInPieces("the release gives no SHA-256 to check it with")
        val here = openInstalled().use { file ->
            contentsOf(file.length()) { from, count -> ByteArray(count).also { file.readAt(from, it, count) } }
        } ?: notInPieces("the list of files in the installed app could not be read")
        val new = contentsOf(size) { from, count -> ask(apk.url, from, count.toLong(), size) { it.readNBytes(count) } }
            ?: notInPieces("the list of files in the release could not be read")
        val plan = planFor(here, new)
        if (plan.toFetch * PERCENT > size * MOST_PERCENT) {
            notInPieces("${plan.toFetch}B of its ${size}B are new, so pieces would save next to nothing")
        }
        if (plan.requests > MOST_REQUESTS) notInPieces("it would take ${plan.requests} requests")
        return plan
    }

    private suspend fun FlowCollector<DownloadState>.putTogether(release: Release, target: File, built: File) {
        val known = look(release)
        val plan = known.plan ?: notInPieces(known.whyWhole.orEmpty())
        val apk = checkNotNull(release.apk)
        val part = target.partialDownload().length()
        if (part > 0 && plan.size - part <= plan.toFetch) notInPieces("${part}B of the whole file are here already")
        // Never both beside each other: the room for one of them is what was looked at.
        target.dropPartialDownload()
        if (built.length() > plan.size) built.delete()
        Diag.log(
            TAG,
            "dewidebug v${release.version} is put together: ${plan.toFetch}B to fetch, ${built.length()}B were here",
        )
        built.noteBeside().writeText(plan.asNote())
        write(plan, apk.url, built)
        val sum = sha256(built)
        if (sum != apk.sha256) notInPieces("put together its SHA-256 is $sum, and the release says ${apk.sha256}")
        if (!built.renameTo(target)) {
            built.copyTo(target, overwrite = true)
            built.delete()
        }
        built.noteBeside().delete()
        Diag.log(TAG, "dewidebug v${release.version} was put together and is the released file, SHA-256 $sum")
        emit(DownloadState.Downloaded(target.absolutePath))
    }

    /** Each step comes after the one before it, so the length of [built] says where to go on. */
    private suspend fun FlowCollector<DownloadState>.write(plan: UpdatePlan, url: HttpUrl, built: File) {
        val had = built.length()
        var end = 0L
        var fetched = 0L
        FileOutputStream(built, true).use { out ->
            for (step in plan.steps) {
                val left = step.after((had - end).coerceIn(0, step.bytes))
                end += step.bytes
                if (step is UpdatePlan.Step.Fetch) fetched += step.bytes - left.bytes
                when (left) {
                    is UpdatePlan.Step.Here -> copy(left, out)
                    is UpdatePlan.Step.Fetch -> fetch(left, url, plan, fetched, out).also { fetched += left.bytes }
                }
            }
        }
    }

    private fun copy(step: UpdatePlan.Step.Here, out: OutputStream) {
        if (step.bytes == 0L) return
        openInstalled().use { file ->
            val buffer = ByteArray(BUFFER)
            var done = 0L
            while (done < step.bytes) {
                val count = minOf(step.bytes - done, BUFFER.toLong()).toInt()
                file.readAt(step.from + done, buffer, count)
                out.write(buffer, 0, count)
                done += count
            }
        }
    }

    private suspend fun FlowCollector<DownloadState>.fetch(
        step: UpdatePlan.Step.Fetch,
        url: HttpUrl,
        plan: UpdatePlan,
        before: Long,
        out: OutputStream,
    ) {
        if (step.bytes == 0L) return
        ask(url, step.from, step.bytes, plan.size) { body ->
            val buffer = ByteArray(BUFFER)
            var got = 0L
            var told = 0L
            while (got < step.bytes) {
                currentCoroutineContext().ensureActive()
                val read = body.read(buffer, 0, minOf(step.bytes - got, BUFFER.toLong()).toInt())
                if (read < 0) throw EOFException("unexpected end of stream after $got of ${step.bytes} bytes")
                out.write(buffer, 0, read)
                got += read
                if (got - told >= TELL_EVERY || got == step.bytes) {
                    told = got
                    emit(DownloadState.Downloading(before + got, plan.toFetch))
                }
            }
        }
    }

    private inline fun <T> ask(url: HttpUrl, from: Long, bytes: Long, size: Long, read: (InputStream) -> T): T {
        val range = "bytes=$from-${from + bytes - 1}"
        return client.newCall(Request.Builder().url(url.value).header("Range", range).build()).execute().use { answer ->
            if (answer.isBusy) throw IOException("HTTP ${answer.code}")
            if (answer.code != PARTIAL_CONTENT) notInPieces("asked for a part, the server answered HTTP ${answer.code}")
            val sent = ContentRange.of(answer)
            if (sent != ContentRange(from, size)) notInPieces("asked for $range of $size, the server sent $sent")
            read(answer.body.byteStream())
        }
    }

    /** Says nothing about whether it can send parts, unlike every other answer that is not one. */
    private val Response.isBusy: Boolean get() = code >= SERVER_ERRORS || code == TIMED_OUT || code == TOO_MANY

    private fun openInstalled(): RandomAccessFile = try {
        RandomAccessFile(installed(), "r")
    } catch (e: IOException) {
        notInPieces("the installed app could not be opened", e)
    }

    private fun RandomAccessFile.readAt(from: Long, buffer: ByteArray, count: Int) = try {
        seek(from)
        readFully(buffer, 0, count)
    } catch (e: IOException) {
        notInPieces("the installed app could not be read at $from", e)
    }

    private fun notInPieces(why: String, cause: IOException? = null): Nothing = throw NotInPieces(why, cause)

    private companion object {
        const val TAG = "update"
        const val PARTIAL_CONTENT = 206
        const val TIMED_OUT = 408
        const val TOO_MANY = 429
        const val SERVER_ERRORS = 500
        const val BUFFER = 64 * 1024
        const val TELL_EVERY = 256 * 1024L
        const val PERCENT = 100
        const val MOST_PERCENT = 90

        /** Real releases took 11 to 14. */
        const val MOST_REQUESTS = 40
        const val ATTEMPTS_WITHOUT_A_BYTE = 2
    }
}

/** What is put together so far. [UpdateFiles] keeps and drops it with the rest of its release. */
internal fun File.inPieces(): File = File("$path.pieces")

/** [UpdatePlan.asNote] of the pieces. */
internal fun File.noteBeside(): File = File("$path.plan")

private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(file.inputStream(), digest).use { it.copyTo(OutputStream.nullOutputStream()) }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
