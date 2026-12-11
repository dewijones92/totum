package com.dewijones92.totum.targets

import com.dewijones92.totum.backup.BackupService
import org.junit.Assert.assertEquals
import org.junit.Test

class TargetColoursBackupTest {

    private class Base : BackupService.BackupSettings {
        override fun export(): Map<String, String> = emptyMap()

        override fun restore(values: Map<String, String>) = Unit
    }

    private var chosen: Map<String, Long> = emptyMap()
    private val restored = mutableListOf<Map<String, Long>>()
    private val settings = Base().withTargetColoursOf(read = { chosen }, apply = { restored += it })

    @Test
    fun `the colours chosen for devices travel in the backup and are handed back on restore`() {
        chosen = mapOf("lg-tv" to 0xFF0089B0L, "phone" to 0xFF7B3FE4L)

        val exported = settings.export()
        settings.restore(exported)

        assertEquals(setOf("target-colours.v1"), exported.keys)
        assertEquals(listOf(chosen), restored)
    }

    @Test
    fun `a phone with no chosen colour exports nothing, and a backup without any restores nothing`() {
        assertEquals(emptyMap<String, String>(), settings.export())

        settings.restore(emptyMap())

        assertEquals(emptyList<Map<String, Long>>(), restored)
    }

    @Test
    fun `an unreadable saved value is survived, nothing is restored from it`() {
        settings.restore(mapOf("target-colours.v1" to "not json"))

        assertEquals(emptyList<Map<String, Long>>(), restored)
    }
}
