package com.dewijones92.totum.kids

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class DriverSeen(val driver: Driver = Driver(), val photo: Bitmap? = null, val known: Boolean = true) {
    fun told(): String = if (known) driver.face.name.lowercase() else "not read yet"
}

@OptIn(ExperimentalCoroutinesApi::class)
class KeptDriver(
    private val folder: File? = null,
    private val writer: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    private val scope = CoroutineScope(SupervisorJob() + writer)
    private val written get() = File(folder, "driver.json")
    private val face get() = File(folder, "face.webp")
    private val now = MutableStateFlow(DriverSeen(known = folder == null))
    private val lost = MutableStateFlow(false)
    private var photoOnDisk: Bitmap? = null
    private var faces = 0
    val seen: StateFlow<DriverSeen> = now.asStateFlow()
    val notKept: StateFlow<Boolean> = lost.asStateFlow()

    suspend fun open() {
        if (now.value.known) return
        val there = withContext(writer) { read() }
        if (!now.value.known) now.value = there
    }

    fun change(by: (Driver) -> Driver) {
        val before = now.value
        if (!before.known) return Diag.warn(KidsCorner.TAG, "the driver is not read yet; nothing is changed")
        val next = by(before.driver)
        if (next.face != before.driver.face) faces++
        show(DriverSeen(next, before.photo.takeIf { next.face == Face.PHOTO }))
    }

    suspend fun photograph(cut: Bitmap): Boolean = withContext(NonCancellable) {
        open()
        val asked = ++faces
        val kept = folder == null || withContext(writer) { putFace(cut) }
        when {
            !kept -> Unit
            asked == faces -> show(DriverSeen(now.value.driver.photographed(), cut))
            else -> keep()
        }
        kept
    }

    fun forget() {
        faces++
        now.value = DriverSeen()
        keep()
        Diag.log(KidsCorner.TAG, "the driver's name and picture are deleted")
    }

    private fun show(next: DriverSeen) {
        val before = told(now.value.driver)
        now.value = next
        keep()
        if (told(next.driver) != before) Diag.log(KidsCorner.TAG, "the driver: ${told(next.driver)}")
    }

    private fun told(driver: Driver) = "${driver.face.name.lowercase()}, named=${driver.name.isNotEmpty()}"

    private fun keep() {
        if (folder != null) scope.launch { lost.value = !put(now.value, folder) }
    }

    private fun put(next: DriverSeen, folder: File): Boolean {
        if (!next.driver.there) {
            folder.listFiles().orEmpty().forEach(File::delete)
            photoOnDisk = null
            return folder.list().isNullOrEmpty()
        }
        val faceIsRight = if (next.photo == null) {
            photoOnDisk = null
            !face.exists() || face.delete()
        } else {
            next.photo === photoOnDisk || putFace(next.photo)
        }
        return writeSafely(written) { it.write(Driver.encode(next.driver).toByteArray()) } && faceIsRight
    }

    private fun putFace(photo: Bitmap): Boolean =
        writeSafely(face) { check(photo.compress(WEBP, GOOD, it)) }.also { if (it) photoOnDisk = photo }

    private fun writeSafely(file: File, fill: (FileOutputStream) -> Unit): Boolean {
        val part = File(file.path + ".part")
        return runCatching {
            file.parentFile?.mkdirs()
            FileOutputStream(part).use {
                fill(it)
                it.fd.sync()
            }
            check(part.renameTo(file))
        }.onFailure {
            part.delete()
            Diag.warn(KidsCorner.TAG, "the driver could not be kept: ${it.javaClass.simpleName}")
        }.isSuccess
    }

    private fun read(): DriverSeen {
        val driver = runCatching { if (written.exists()) Driver.decode(written.readText()) else Driver() }
            .onFailure { Diag.warn(KidsCorner.TAG, "the driver could not be read: ${it.javaClass.simpleName}") }
            .onSuccess { if (it.face != Face.PHOTO) face.delete() }
            .getOrDefault(Driver())
        if (driver.face != Face.PHOTO) return DriverSeen(driver)
        photoOnDisk = BitmapFactory.decodeFile(face.path)
        return photoOnDisk?.let { DriverSeen(driver, it) } ?: DriverSeen(driver.copy(face = Face.NOBODY))
    }

    private companion object {
        val WEBP = Bitmap.CompressFormat.WEBP_LOSSY
        const val GOOD = 88
    }
}
