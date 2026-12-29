package com.dewijones92.totum.update

import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseApk
import com.dewijones92.totum.data.update.SmallerUpdate
import com.dewijones92.totum.data.update.apkDownload
import com.dewijones92.totum.domain.DownloadState
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/** The app that is really installed, and a next version in which the code is another one. */
class TheInstalledAppHelpsToMakeTheNextOneTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val installed = File(context.packageCodePath)
    private val folder = File(context.cacheDir, "next-one-test")
    private val next = File(folder, "next.apk")
    private val target = File(folder, "made.apk")
    private val sent = AtomicLong()

    @Before
    fun startClean() {
        folder.deleteRecursively()
        folder.mkdirs()
    }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun onlyTheCodeIsFetchedAndTheFileIsTheNextVersionByteForByte() {
        val codeBytes = makeTheNextOne()
        val before = sha(installed)
        val whole = DownloadStrategy { _, _, _ -> flow { emit(DownloadState.Failed("the whole file was asked for")) } }
        val release = Release(
            AppVersion.parse("0.1.9")!!,
            "v0.1.9",
            HttpUrl.of("https://example.org"),
            null,
            ReleaseApk(HttpUrl.of("https://example.org/totum.apk"), next.length(), sha(next)),
        )

        val end = runBlocking {
            SmallerUpdate(sendingParts(), { installed }, whole)
                .download(release, release.apkDownload()!!, target).last()
        }

        assertEquals(DownloadState.Downloaded(target.absolutePath), end)
        assertEquals(sha(next), sha(target))
        assertTrue("sent $sent, the code has $codeBytes", sent.get() < codeBytes + LIST_AND_GAPS)
        assertEquals("the installed app is only read", before, sha(installed))
    }

    /** Another byte in classes.dex, and in the list the checksum that says so. Gives the packed size of classes.dex. */
    private fun makeTheNextOne(): Long {
        installed.copyTo(next, overwrite = true)
        RandomAccessFile(next, "rw").use { file ->
            val tail = ByteArray(minOf(TAIL, file.length()).toInt())
            val tailFrom = file.length() - tail.size
            file.seek(tailFrom)
            file.readFully(tail)
            val list = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
            val at = (0..tail.size - ENTRY - CODE.length).first {
                list.getInt(it) == ENTRY_MARK && list.getShort(it + 28).toInt() == CODE.length &&
                    String(tail, it + ENTRY, CODE.length) == CODE
            }
            file.seek(tailFrom + at + 16)
            file.writeInt(list.getInt(at + 16).inv())
            val inside = list.getInt(at + 42).toUInt().toLong() + 5_000
            file.seek(inside)
            val old = file.read()
            file.seek(inside)
            file.write(old xor 1)
            return list.getInt(at + 20).toUInt().toLong()
        }
    }

    private fun sendingParts() = OkHttpClient.Builder().addInterceptor { chain ->
        val (from, to) = chain.request().header("Range")!!.removePrefix("bytes=").split('-').map { it.toLong() }
        val bytes = ByteArray((to - from + 1).toInt())
        RandomAccessFile(next, "r").use { file ->
            file.seek(from)
            file.readFully(bytes)
        }
        sent.addAndGet(bytes.size.toLong())
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
            .header("Content-Range", "bytes $from-$to/${next.length()}")
            .body(bytes.toResponseBody())
            .build()
    }.build()

    private fun sha(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            generateSequence { input.read(buffer).takeIf { it >= 0 } }.forEach { digest.update(buffer, 0, it) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val CODE = "classes.dex"
        const val ENTRY = 46
        const val ENTRY_MARK = 0x02014b50
        const val TAIL = 4L * 1024 * 1024
        const val LIST_AND_GAPS = 2_000_000L
    }
}
