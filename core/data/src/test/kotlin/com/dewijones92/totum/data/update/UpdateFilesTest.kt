package com.dewijones92.totum.data.update

import com.dewijones92.totum.common.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UpdateFilesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val files by lazy { UpdateFiles({ temp.root }, { _, _ -> ApkVerdict.Genuine }) }

    private fun release(build: Int) = Release(
        AppVersion.parse("0.1.$build")!!,
        "v0.1.$build",
        HttpUrl.of("https://example.org/v0.1.$build"),
        "2026-12-24T10:19:08Z",
        ReleaseApk(HttpUrl.of("https://example.org/v0.1.$build/totum.apk"), 100),
    )

    private fun put(name: String, bytes: Int) = File(temp.root, name).writeBytes(ByteArray(bytes))

    private fun names() = temp.root.list().orEmpty().sorted()

    @Test
    fun `a part is still known by its release after a restart`() {
        files.remember(release(1324).copy(notes = "not kept"))
        put("totum-0.1.1324.apk.part", 80)

        assertEquals(listOf(HeldUpdate(release(1324), 80, whole = false)), files.held())
    }

    @Test
    fun `what is put together so far is held too, and is noted with the checksum of its release`() {
        val known = release(1324).let { it.copy(apk = it.apk!!.copy(sha256 = "ab12")) }
        files.remember(known)
        put("totum-0.1.1324.apk.pieces", 60)

        assertEquals(HeldUpdate(known, 60, whole = false, fetched = 0, toFetch = null), files.held().single())
        assertEquals(0, files.missingRoomFor(known))
        val huge = known.copy(apk = known.apk!!.copy(sizeBytes = Long.MAX_VALUE / 2))
        assertTrue(files.missingRoomFor(huge) > 0)
    }

    @Test
    fun `of pieces only what was fetched makes an older release half here, out of what there is to fetch`() {
        files.remember(release(1324))
        val note = File(temp.root, "totum-0.1.1324.apk.pieces.plan")
        fun heldAt(bytes: Int): HeldUpdate {
            put("totum-0.1.1324.apk.pieces", bytes)
            return files.held().single()
        }

        note.writeText("c50 f10 c20 f20")
        assertEquals(HeldUpdate(release(1324), 55, whole = false, fetched = 5, toFetch = 30), heldAt(55))
        assertFalse("55 of 100 are here, and next to nothing was fetched", heldAt(55).halfHere)
        assertFalse(heldAt(84).halfHere)
        assertTrue("15 of the 30", heldAt(85).halfHere)

        for (damaged in listOf("", "c50 f", "c50 fx c20", "c50 f-5")) {
            note.writeText(damaged)
            assertFalse(damaged, heldAt(95).halfHere)
        }
        note.delete()
        assertFalse(heldAt(95).halfHere)
    }

    @Test
    fun `a whole file is held whole`() {
        files.remember(release(1324))
        put("totum-0.1.1324.apk", 100)

        assertEquals(listOf(HeldUpdate(release(1324), 100, whole = true)), files.held())
    }

    @Test
    fun `a note with no bytes, bytes with no note and a damaged note are not held`() {
        files.remember(release(1324))
        put("totum-0.1.1330.apk.part", 80)
        File(temp.root, "totum-0.1.1340.apk.json").writeText("{\"tag_na")
        put("totum-0.1.1340.apk.part", 80)

        assertEquals(emptyList<HeldUpdate>(), files.held())
    }

    @Test
    fun `tidying keeps every file of the releases kept and nothing else`() {
        val kept = listOf("", ".part", ".part.origin", ".json").map { "totum-0.1.1324.apk$it" }
        (kept + listOf("totum-0.1.13.apk", "totum-0.1.132.apk.part", "totum-0.1.1352.apk")).forEach { put(it, 1) }

        files.keepOnly(listOf(release(1324)))

        assertEquals(kept.sorted(), names())
    }

    @Test
    fun `tidying with nothing to keep empties the folder`() {
        put("totum-0.1.1324.apk.part", 1)

        files.keepOnly(emptyList())

        assertTrue(names().isEmpty())
    }

    @Test
    fun `there is no verdict on a file that is not there`() {
        assertNull(files.verdictOn(release(1324)))
        put("totum-0.1.1324.apk", 1)
        assertEquals(ApkVerdict.Genuine, files.verdictOn(release(1324)))
    }
}
