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

    private companion object {
        val NO_SETTINGS = object : BackupService.BackupSettings {
            override fun export(): Map<String, String> = emptyMap()
            override fun restore(values: Map<String, String>) = Unit
        }
    }
}
