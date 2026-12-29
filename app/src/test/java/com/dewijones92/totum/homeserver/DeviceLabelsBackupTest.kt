package com.dewijones92.totum.homeserver

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.data.home.DeviceMark
import com.dewijones92.totum.data.home.SignedInDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DeviceLabelsBackupTest {

    private val tablet = SignedInDevice("a1", "Acme Tab 5 (a3f9)")
    private val kitchen = DeviceMark("Kitchen tablet", "🍳", "Lives on the shelf")
    private val nothing = object : BackupService.BackupSettings {
        override fun export(): Map<String, String> = emptyMap()
        override fun restore(values: Map<String, String>) = Unit
    }

    @Before
    fun clear() = Breadcrumbs.clear()

    private fun logged() = Breadcrumbs.snapshot().joinToString("\n") { it.message }

    @Test
    fun `labels are kept as text, and a backup carries them to another phone`() {
        var kept: String? = null
        val here = DeviceLabelStore(null) { kept = it }
        assertTrue("none, so the backup has no key", nothing.withDeviceLabels(here).export().isEmpty())

        here.change { it.put(tablet, kitchen) }
        val there = DeviceLabelStore()
        nothing.withDeviceLabels(there).restore(nothing.withDeviceLabels(here).export())

        assertEquals(kitchen, there.labels.value.of("a1"))
        assertEquals("after a restart", kitchen, DeviceLabelStore(kept).labels.value.of("a1"))
    }

    @Test
    fun `labels that cannot be read are said to be so and never quoted, whether kept or restored`() {
        val broken = """{"devices":[{"signIn":"a1","letters":"a3f9","mark":"Kitchen tablet"}]}"""
        val store = DeviceLabelStore(broken)
        nothing.withDeviceLabels(store).restore(mapOf(DeviceLabelsBackup.KEY to broken))

        assertEquals(emptyList<Any>(), store.labels.value.devices)
        assertTrue(logged(), "could not be read" in logged())
        assertFalse(logged(), "Kitchen" in logged())
    }

    @Test
    fun `the log gets a count and no word of a label`() {
        DeviceLabelStore().change { it.put(tablet, kitchen) }

        assertTrue(logged(), "1 device(s) have a label" in logged())
        listOf("Kitchen", "shelf", "Acme").forEach { assertFalse(it, it in logged()) }
    }
}
