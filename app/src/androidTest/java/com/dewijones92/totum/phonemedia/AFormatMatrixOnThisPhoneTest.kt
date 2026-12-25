package com.dewijones92.totum.phonemedia

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.data.phone.PhoneMediaQuery
import com.dewijones92.totum.domain.PhoneMediaEntry
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.picture
import com.dewijones92.totum.domain.routeNow
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.support.PhoneMediaFixtures
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import java.io.IOException

class AFormatMatrixOnThisPhoneTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val source = MediaStorePhoneSource(context)
    private val photos = PhotoProbe(context)

    @Test
    fun everyCorpusFileIsLookedUpThroughTheOnThisPhoneRoute(): Unit = runBlocking {
        val folder = InstrumentationRegistry.getArguments().getString("folder") ?: DEFAULT_FOLDER
        PhoneMediaFixtures.grantMediaPermissions()
        assumeTrue(
            "no folder named $folder is on this device: nothing to measure, and no scan to wait for",
            PhoneMediaFixtures.hasFolder(folder) || listedUnder(folder) > 0,
        )
        val found = waitForTheScan(folder)
        assumeTrue(
            "the folder $folder is on this device, but the media store listed nothing in it for " +
                "${SCAN_MAX_MS / 1_000} s: nothing to measure",
            found > 0,
        )
        val rows = JSONArray()
        for (kind in PhoneMediaKind.entries) {
            for (entry in everyEntry(kind, folder)) rows.put(row(entry))
        }
        val device = JSONObject()
            .put("model", Build.MODEL)
            .put("sdk", Build.VERSION.SDK_INT)
            .put("hardware", Build.HARDWARE)
        val out = File(File(context.getExternalFilesDir(null), "format-matrix"), "phone-route").apply { mkdirs() }
        val report = JSONObject().put("device", device).put("folder", folder).put("entries", rows)
        File(out, "phone-route-matrix.json").writeText(report.toString(1))
        Log.i(TAG, "dewidebug format-matrix phone-route wrote ${rows.length()} entr(ies) to $out")
    }

    private suspend fun waitForTheScan(folder: String): Int {
        var last = -1
        var steadySince = System.currentTimeMillis()
        val started = steadySince
        while (System.currentTimeMillis() - started < SCAN_MAX_MS) {
            val now = listedUnder(folder)
            if (now != last) {
                Log.i(TAG, "dewidebug format-matrix phone-route: $now file(s) listed under $folder")
                last = now
                steadySince = System.currentTimeMillis()
            } else if (now > 0 && System.currentTimeMillis() - steadySince > SCAN_STEADY_MS) {
                return now
            }
            Thread.sleep(SCAN_POLL_MS)
        }
        return last.coerceAtLeast(0)
    }

    private suspend fun listedUnder(folder: String): Int = PhoneMediaKind.entries.sumOf { everyEntry(it, folder).size }

    private suspend fun everyEntry(kind: PhoneMediaKind, folder: String): List<PhoneMediaEntry> {
        val entries = ArrayList<PhoneMediaEntry>()
        var offset = 0
        while (true) {
            val page = source.page(PhoneMediaQuery(kind, folder = folder, offset = offset))
            entries += page.entries
            offset = page.next ?: return entries
        }
    }

    private suspend fun row(entry: PhoneMediaEntry): JSONObject {
        val name = File(entry.path).name
        val thumbnail = photos.describe(photos.coil(PhoneMediaIds.thumbnail(entry.kind, entry.key).value, THUMB))
        val json = JSONObject()
            .put("file", name)
            .put("tab", entry.kind.key)
            .put("title", entry.title)
            .put("mime", entry.mimeType ?: JSONObject.NULL)
            .put("durationMs", entry.durationMs ?: JSONObject.NULL)
            .put("width", entry.width ?: JSONObject.NULL)
            .put("height", entry.height ?: JSONObject.NULL)
            .put("bytes", entry.sizeBytes ?: JSONObject.NULL)
            .put("contentKind", entry.contentKind.name)
            .put("readable", readability(entry.path))
            .put("thumbnail", thumbnail)
        val playable = entry.toPlayableOrNull()
        if (playable != null) {
            json.put("handle", playable.handle.javaClass.simpleName)
                .put("picture", playable.picture.name)
                .put("route", routeOf(playable))
        } else {
            json.put("photo", photos.measure(entry))
        }
        Log.i(TAG, "dewidebug format-matrix phone-route ${entry.kind.key} $name: ${json.toString().take(LOG_CHARS)}")
        return json
    }

    private fun routeOf(playable: PlayableItem): String =
        playable.routeNow(onDisk = null, offline = false, audioPreferred = false).javaClass.simpleName

    private fun readability(path: String): String = try {
        FileInputStream(File(path)).use { stream -> "readable (${stream.read(ByteArray(HEAD_BYTES))} bytes)" }
    } catch (failure: IOException) {
        "NOT readable: ${failure.javaClass.simpleName} ${failure.message}"
    }

    private companion object {
        const val TAG = "dewidebug"
        const val DEFAULT_FOLDER = "format-corpus"
        const val SCAN_MAX_MS = 240_000L
        const val SCAN_STEADY_MS = 20_000L
        const val SCAN_POLL_MS = 3_000L
        const val HEAD_BYTES = 4096
        const val THUMB = 320
        const val LOG_CHARS = 600
    }
}
