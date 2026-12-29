package com.dewijones92.totum.playback

import com.dewijones92.totum.backup.BackupService
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerChoicesBackupTest {

    private class Phone(var choices: PlayerChoices = PlayerChoices()) {
        val settings = NO_SETTINGS.withPlayerChoicesOf(
            read = { choices },
            add = { added ->
                choices = PlayerChoices(
                    speed = added.speed ?: choices.speed,
                    skipSilence = added.skipSilence ?: choices.skipSilence,
                    boost = added.boost ?: choices.boost,
                )
            },
        )
    }

    private val old = PlayerChoices(speed = 1.5f, skipSilence = true, boost = VolumeBoost.EVEN_OUT)

    @Test
    fun `a new phone has the speed, skip silence and boost of the old one`() {
        val new = Phone()

        new.settings.restore(Phone(old).settings.export())

        assertEquals(old, new.choices)
    }

    @Test
    fun `what was chosen on this phone stays, also when it is the ordinary speed or off`() {
        val own = PlayerChoices(speed = 1f, skipSilence = false, boost = VolumeBoost.OFF)
        val phone = Phone(own)

        phone.settings.restore(Phone(old).settings.export())

        assertEquals(own, phone.choices)
    }

    @Test
    fun `only what was never chosen here is added`() {
        val phone = Phone(PlayerChoices(speed = 2f))

        phone.settings.restore(Phone(old).settings.export())

        assertEquals(old.copy(speed = 2f), phone.choices)
    }

    @Test
    fun `a phone where nothing was chosen puts nothing in the file`() {
        assertEquals(emptyMap<String, String>(), Phone().settings.export())
    }

    @Test
    fun `a part that cannot be read, or a speed the player does not have, is left out`() {
        assertEquals(PlayerChoices(skipSilence = true), decodePlayerChoices("speed=fast,skipSilence=true,boost=LOUDER"))
        assertEquals(PlayerChoices(), decodePlayerChoices("speed=40.0"))
        assertEquals(PlayerChoices(), decodePlayerChoices("speed=NaN"))
        assertEquals(PlayerChoices(), decodePlayerChoices(""))
    }

    @Test
    fun `a speech-aware boost in an older file comes back as evening out, and off stays off`() {
        fun restored(boost: VolumeBoost, way: String): VolumeBoost? = Phone().apply {
            settings.restore(Phone(PlayerChoices(boost = boost)).settings.export() + ("speechGate" to way))
        }.choices.boost

        for (way in listOf("MEASURE", "LIFT")) {
            assertEquals(VolumeBoost.EVEN_OUT, restored(VolumeBoost.AUTO, way))
            assertEquals(VolumeBoost.EVEN_OUT, restored(VolumeBoost.EVEN_OUT, way))
            assertEquals(VolumeBoost.OFF, restored(VolumeBoost.OFF, way))
        }
        assertEquals("it was never on", VolumeBoost.AUTO, restored(VolumeBoost.AUTO, "OFF"))
        assertEquals("a way nobody knows", VolumeBoost.AUTO, restored(VolumeBoost.AUTO, "SHOUT"))
    }

    @Test
    fun `an older file with a speech-aware way and no boost adds nothing`() {
        val phone = Phone()

        phone.settings.restore(mapOf("speechGate" to "LIFT"))

        assertEquals(PlayerChoices(), phone.choices)
    }

    @Test
    fun `an older file does not change a boost chosen on this phone`() {
        val phone = Phone(PlayerChoices(boost = VolumeBoost.AUTO))

        val older = Phone(PlayerChoices(boost = VolumeBoost.AUTO)).settings.export() + ("speechGate" to "LIFT")
        phone.settings.restore(older)

        assertEquals(VolumeBoost.AUTO, phone.choices.boost)
    }

    private companion object {
        val NO_SETTINGS = object : BackupService.BackupSettings {
            override fun export(): Map<String, String> = emptyMap()
            override fun restore(values: Map<String, String>) = Unit
        }
    }
}
