package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.data.home.HomeSeverity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PiWentBackTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val note by lazy { folder.root.resolve(PiWentBack.NOTE) }

    private fun problems(running: String = "0.1.1076") = runBlocking {
        val wentBack = PiWentBack(note, running)
        val probes = HomeHealth.Probes(
            { 200_000_000_000L },
            { HomeHealth.AiState.SIGNED_IN },
            wentBack = wentBack::current,
        )
        HomeHealth(probes).problems(emptyList())
    }

    @Test
    fun `a Pi that went back tells the phone from which release, until the note is gone`() {
        assertEquals(emptyList<Any>(), problems())

        note.writeText("0.1.1130 0.1.1076\n")
        val told = problems().single()

        assertEquals("pi-went-back:0.1.1130", told.key)
        assertEquals(HomeSeverity.WARNING, told.severity)
        assertEquals(
            "↩️ The Pi went back to 0.1.1076: 0.1.1130 did not work there. It takes the next release by itself",
            told.text,
        )

        note.delete()
        assertEquals(emptyList<Any>(), problems())
    }

    @Test
    fun `a note left over from another release, or one that is not two releases, says nothing`() {
        note.writeText("0.1.1130 0.1.1076\n")
        assertEquals(emptyList<Any>(), problems(running = "0.1.1131"))

        listOf("", "0.1.1130", "0.1.1130 dev", "<b>0.1.1130 0.1.1076", "0.1.1130 0.1.1076 more").forEach { odd ->
            note.writeText(odd)
            assertEquals(odd, emptyList<Any>(), problems())
        }
    }
}
