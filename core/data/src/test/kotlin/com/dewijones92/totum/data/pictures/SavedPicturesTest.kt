package com.dewijones92.totum.data.pictures

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SavedPicturesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val dir by lazy { File(folder.root, "pictures") }
    private val art = "https://pictures.example/show.jpg"

    private fun still(video: String, file: String) = "https://i.ytimg.com/vi/$video/$file"

    @Test
    fun `a saved picture is found again by a new process`() {
        assertTrue(SavedPictures(dir).save(PictureLink(art), byteArrayOf(1, 2, 3)))

        val found = SavedPictures(dir).find(art)

        assertEquals(listOf<Byte>(1, 2, 3), found?.file?.readBytes()?.toList())
        assertEquals(true, found?.sameLink)
    }

    @Test
    fun `another size of the same video's picture finds the saved one and says it is another link`() {
        val saved = SavedPictures(dir)
        saved.save(PictureLink(still("aaaaaaaaaaa", "hq720.jpg?sqp=one&rs=two")), byteArrayOf(1))

        assertEquals(false, saved.find(still("aaaaaaaaaaa", "maxresdefault.jpg"))?.sameLink)
        assertNull(saved.find(still("bbbbbbbbbbb", "hq720.jpg")))
    }

    @Test
    fun `other servers' links are told apart by the whole link`() {
        assertNotEquals(PictureLink("$art?a=1").key, PictureLink("$art?a=2").key)
        val pretend = "https://pictures.example/vi/aaaaaaaaaaa/"
        assertNotEquals(PictureLink("${pretend}one.jpg").key, PictureLink("${pretend}two.jpg").key)
    }

    @Test
    fun `the total is counted, and nothing more is saved once it is reached`() {
        val saved = SavedPictures(dir, maxBytes = 10)
        saved.save(PictureLink("$art?1"), ByteArray(6))
        saved.save(PictureLink("$art?2"), ByteArray(6))

        assertEquals(PictureUsage(2, 12), saved.usage.value)
        assertFalse(saved.hasRoom)
        assertFalse(saved.save(PictureLink("$art?3"), ByteArray(1)))
    }

    @Test
    fun `a removed picture's file is gone and its room is given back`() {
        val saved = SavedPictures(dir)
        val link = PictureLink(art)
        saved.save(link, ByteArray(6))

        assertEquals(1, saved.remove(listOf(link.key)))

        assertEquals(PictureUsage(0, 0), saved.usage.value)
        assertEquals(emptyList<File>(), dir.listFiles().orEmpty().toList())
    }

    @Test
    fun `a file that vanished is not offered, and a half-written one is cleared away`() {
        val saved = SavedPictures(dir)
        saved.save(PictureLink(art), ByteArray(6))
        dir.listFiles().orEmpty().forEach { it.delete() }
        assertNull(saved.find(art))

        File(dir, "half.picture.part").writeBytes(ByteArray(3))
        assertEquals(PictureUsage(0, 0), SavedPictures(dir).load())
        assertEquals(emptyList<File>(), dir.listFiles().orEmpty().toList())
    }
}
