package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.backup.BackupItem
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException

class HomeUploadFrameTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private val item = BackupItem(
        "torrent:abc:1",
        "torrent",
        "🎬 Amélie\nline two",
        contentKind = "STANDARD",
        playbackType = "VIDEO",
    )
    private val media = ByteArray(200_000) { (it % 251).toByte() }

    private fun body(stillWanted: () -> Boolean = { true }, onSent: (Long, Long) -> Unit = { _, _ -> }) =
        HomeUploadBody(item, temp.newFile().apply { writeBytes(media) }, stillWanted, onSent)

    @Test
    fun `what the phone writes, the Pi reads back - the item, then exactly the file's bytes`() {
        val wire = Buffer()
        val body = body()
        body.writeTo(wire)
        assertEquals("the length announced is the length sent", body.contentLength(), wire.size)

        val received = wire.inputStream()
        val framed = HomeUploadFrame.readHeader(received)!!

        assertEquals(item, framed.item)
        assertEquals("the file's size is worked out from this", body.contentLength() - media.size, framed.headerBytes)
        assertArrayEquals(media, received.readBytes())
    }

    @Test
    fun `a first line that is not an item, or never ends, is no item`() {
        assertNull(HomeUploadFrame.readHeader(ByteArrayInputStream("hello\nworld".toByteArray())))
        assertNull(HomeUploadFrame.readHeader(ByteArrayInputStream("{}\n".toByteArray())))

        val endless = ByteArrayInputStream(ByteArray(HomeUploadFrame.MAX_HEADER_BYTES * 4) { 'x'.code.toByte() })
        assertNull(HomeUploadFrame.readHeader(endless))
        assertTrue("it gave up at the limit", endless.available() > HomeUploadFrame.MAX_HEADER_BYTES)
    }

    @Test
    fun `an upload stopped part way sends no more of the file`() {
        val wire = Buffer()
        val sent = mutableListOf<Long>()
        val body = body(stillWanted = { sent.size < 2 }, onSent = { soFar, _ -> sent += soFar })

        assertThrows(IOException::class.java) { body.writeTo(wire) }

        assertEquals(2, sent.size)
        assertTrue("sent ${wire.size} of ${body.contentLength()}", wire.size < body.contentLength())
    }
}
