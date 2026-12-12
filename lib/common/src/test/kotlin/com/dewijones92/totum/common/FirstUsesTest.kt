package com.dewijones92.totum.common

import com.dewijones92.totum.common.FirstUses.Feature
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FirstUsesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private class Held(var uses: List<FirstUses.Use> = emptyList(), var saves: Int = 0) : FirstUses.Memory {
        override fun load() = uses

        override fun save(uses: List<FirstUses.Use>) {
            this.uses = uses
            saves++
        }
    }

    @Before
    fun reset() {
        FirstUses.resetForTest()
        Vitals.clear()
        Breadcrumbs.clear()
    }

    @After
    fun tidy() {
        FirstUses.resetForTest()
        Vitals.clear()
        Breadcrumbs.clear()
    }

    @Test
    fun `the first use of a feature on a phone is remembered with its inputs and outcome`() {
        val held = Held()
        FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = held, clockMs = { 1_000L })

        FirstUses.note(Feature.DEVICE_COLOUR_FROM_NAME, "lounge TV", "painted #FF8800")

        val use = held.uses.single()
        assertEquals(Feature.DEVICE_COLOUR_FROM_NAME, use.feature)
        assertEquals("lounge TV", use.inputs)
        assertEquals("painted #FF8800", use.outcome)
        assertEquals("1", Vitals.snapshot()["firstUses.proved"])
        assertTrue(
            "the line a report carries says what proved it",
            Breadcrumbs.snapshot().any {
                it.tag == "first-use" && "DEVICE_COLOUR_FROM_NAME" in it.message && "lounge TV" in it.message
            },
        )
    }

    @Test
    fun `a second use of the same feature changes nothing and says nothing`() {
        val held = Held()
        FirstUses.configure(true, "", held, clockMs = { 1_000L })
        FirstUses.note(Feature.DECODE_LIMITS_PURGED, "first inputs", "first outcome")
        val lines = Breadcrumbs.snapshot().count { it.tag == "first-use" }

        FirstUses.note(Feature.DECODE_LIMITS_PURGED, "later inputs", "later outcome")

        assertEquals(1, held.saves)
        assertEquals("first inputs", held.uses.single().inputs)
        assertEquals(lines, Breadcrumbs.snapshot().count { it.tag == "first-use" })
    }

    @Test
    fun `on an emulator or under a test run nothing is recorded and the report says why`() {
        val held = Held()
        FirstUses.configure(realPhone = false, notAPhoneBecause = "an emulator", memory = held)

        FirstUses.note(Feature.THROTTLE_ROUTE_CHANGED, "inputs", "outcome")

        assertTrue(held.uses.isEmpty())
        assertEquals(mapOf("firstUses" to "not recorded on this device: an emulator"), FirstUses.report())
        assertFalse("nothing proved is not counted", Vitals.snapshot().containsKey("firstUses.proved"))
    }

    @Test
    fun `before it is set up a note is ignored rather than thrown`() {
        FirstUses.note(Feature.THROTTLE_GAVE_UP, "inputs", "outcome")

        assertEquals("not recorded on this device: not set up yet", FirstUses.report().getValue("firstUses"))
    }

    @Test
    fun `the report lists what is proved and what has not been seen yet`() {
        FirstUses.configure(true, "", Held(), clockMs = { 0L })
        assertEquals("none yet", FirstUses.report().getValue("firstUses"))

        FirstUses.note(Feature.CHANNEL_CHOOSER_ASKED, "purpose=GO offered=3", "picked one")

        val report = FirstUses.report()
        assertTrue(report.getValue("firstUses").startsWith("CHANNEL_CHOOSER_ASKED at 1970-01-01T00:00:00Z"))
        assertTrue("purpose=GO offered=3" in report.getValue("firstUses"))
        val waiting = report.getValue("firstUses.notSeenYet")
        assertFalse("CHANNEL_CHOOSER_ASKED" in waiting)
        assertTrue("THROTTLE_ROUTE_CHANGED" in waiting)
    }

    @Test
    fun `what was proved before a restart is still proved after it, in a file`() {
        val file = folder.newFile("first-uses.tsv")
        FirstUses.configure(true, "", FirstUses.FileMemory(file), clockMs = { 5_000L })
        FirstUses.note(Feature.LONG_ONES_CHANNELS_FRESHENED, "why=app opened\tchannels=3\nstale=2", "finished")

        FirstUses.resetForTest()
        FirstUses.configure(true, "", FirstUses.FileMemory(file), clockMs = { 9_000L })
        FirstUses.note(Feature.LONG_ONES_CHANNELS_FRESHENED, "second run", "second run")

        val report = FirstUses.report().getValue("firstUses")
        assertTrue(report, "why=app opened channels=3 stale=2" in report)
        assertFalse(report, "second run" in report)
    }

    @Test
    fun `an unreadable or unknown line in the file is skipped, not fatal`() {
        val file = folder.newFile("first-uses.tsv")
        file.writeText("NOT_A_FEATURE\t1\ta\tb\nDECODE_LIMITS_PURGED\tnot-a-number\ta\tb\ngarbage\n")

        FirstUses.configure(true, "", FirstUses.FileMemory(file))

        assertEquals("none yet", FirstUses.report().getValue("firstUses"))
    }
}
