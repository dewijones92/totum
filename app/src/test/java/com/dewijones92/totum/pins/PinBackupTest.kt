package com.dewijones92.totum.pins

import com.dewijones92.totum.backup.BackupService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinBackupTest {

    private val plain = object : BackupService.BackupSettings {
        var restored: Map<String, String> = emptyMap()
        override fun export(): Map<String, String> = mapOf("autoplay" to "true")
        override fun restore(values: Map<String, String>) {
            restored = values
        }
    }

    private val album = Pin.Album("MPREb_x", "Guitar Recital", null)
    private val show = Pin.Show("feed-1", "https://feed.test/rss", "A show", null)
    private val radio = Pin.Radio(null, "RD1", "Radio 1", null)

    @Test
    fun `a backup carries the pins beside the settings`() {
        val exported = plain.withPins(InMemoryPinStore(listOf(album))).export()

        assertEquals("true", exported["autoplay"])
        assertEquals(listOf(album), PinCodec.decode(exported.getValue("pins.v1")))
    }

    @Test
    fun `restoring adds the backup's pins to the ones already here, once each`() {
        val backup = plain.withPins(InMemoryPinStore(listOf(album, show))).export()
        val here = InMemoryPinStore(listOf(show))

        plain.withPins(here).restore(backup)

        assertEquals(listOf(album.key, show.key), here.pins.value.map { it.key })
        assertTrue(plain.restored.containsKey("autoplay"))
    }

    @Test
    fun `a rearranged order travels in the backup and lands on a new phone as it was`() {
        val old = InMemoryPinStore(listOf(album, show, radio))
        old.move(radio.key, toPlaceOf = album.key)
        val fresh = InMemoryPinStore()

        plain.withPins(fresh).restore(plain.withPins(old).export())

        assertEquals(listOf(radio.key, album.key, show.key), fresh.pins.value.map { it.key })
    }

    @Test
    fun `restoring puts the backup's order back and keeps this phone's own pin as the newest`() {
        val backup = plain.withPins(InMemoryPinStore(listOf(album, show))).export()
        val renamed = show.copy(title = "A show with a new name")
        val here = InMemoryPinStore(listOf(renamed, radio, album))

        plain.withPins(here).restore(backup)

        assertEquals(listOf(album, renamed, radio), here.pins.value)
    }
}
