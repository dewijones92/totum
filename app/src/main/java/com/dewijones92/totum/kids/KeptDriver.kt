package com.dewijones92.totum.kids

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class DriverSeen(val driver: Driver = Driver(), val photo: Bitmap? = null)

class KeptDriver(private val folder: File? = null) {
    private val written get() = File(folder, "driver.json")
    private val face get() = File(folder, "face.webp")
    private val now = MutableStateFlow(read())
    val seen: StateFlow<DriverSeen> = now.asStateFlow()

    fun change(by: (Driver) -> Driver) {
        val next = by(now.value.driver)
        if (next.face != Face.PHOTO) folder?.let { face.delete() }
        show(DriverSeen(next, now.value.photo.takeIf { next.face == Face.PHOTO }))
    }

    suspend fun photograph(cut: Bitmap): Boolean {
        val kept = withContext(Dispatchers.IO) { folder == null || writeSafely(face) { cut.compress(WEBP, GOOD, it) } }
        if (kept) show(DriverSeen(now.value.driver.photographed(), cut))
        return kept
    }

    fun forget() {
        folder?.listFiles().orEmpty().forEach(File::delete)
        now.value = DriverSeen()
        Diag.log(KidsCorner.TAG, "the driver's name and picture are deleted")
    }

    private fun show(next: DriverSeen) {
        if (folder != null) writeSafely(written) { it.write(Driver.encode(next.driver).toByteArray()) }
        val before = told(now.value.driver)
        now.value = next
        if (told(next.driver) != before) Diag.log(KidsCorner.TAG, "the driver: ${told(next.driver)}")
    }

    private fun told(driver: Driver) = "${driver.face.name.lowercase()}, named=${driver.name.isNotEmpty()}"

    private fun writeSafely(file: File, fill: (FileOutputStream) -> Unit): Boolean = runCatching {
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        FileOutputStream(part).use {
            fill(it)
            it.fd.sync()
        }
        check(part.renameTo(file))
    }.onFailure { Diag.warn(KidsCorner.TAG, "the driver could not be kept: ${it.javaClass.simpleName}") }.isSuccess

    private fun read(): DriverSeen {
        if (folder == null || !written.exists()) return DriverSeen()
        val driver = runCatching { Driver.decode(written.readText()) }
            .onFailure { Diag.warn(KidsCorner.TAG, "the driver could not be read: ${it.javaClass.simpleName}") }
            .getOrDefault(Driver())
        val photo = if (driver.face == Face.PHOTO) BitmapFactory.decodeFile(face.path) else null
        return if (driver.face == Face.PHOTO && photo == null) {
            DriverSeen(driver.copy(face = Face.NOBODY))
        } else {
            DriverSeen(driver, photo)
        }
    }

    private companion object {
        val WEBP = Bitmap.CompressFormat.WEBP_LOSSY
        const val GOOD = 88
    }
}
