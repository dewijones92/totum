package com.dewijones92.totum.kids

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.backup.withExtra
import com.dewijones92.totum.kidlock.KidLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KidsCornerBackupTest {
    private object Base : BackupService.BackupSettings {
        override fun export(): Map<String, String> = emptyMap()

        override fun restore(values: Map<String, String>) = Unit
    }

    private val all = Language.entries.toSet()
    private val find = Skill.of(Game.FIND, Language.WELSH)

    private fun aCorner() = KidsCorner(InMemoryKidsStore(), KidLock(), SilentKidsVoice())

    private fun heldHere() = aCorner().apply {
        change("test") { it.copy(music = false) }
        byHand("test") {
            it.set(find, Step.FOURTH).hold(find, true)
                .resize(Movement.DRAG, Step.THIRD, all).holdSize(Movement.DRAG, true, all)
                .resize(Movement.WIPE, Step.SIXTH, all)
        }
    }

    @Test
    fun `both kinds of hold travel in the backup beside the choices, and how a child plays does not`() {
        val saved = Base.withKidsCorner(heldHere()).export()
        assertEquals(setOf("kidscorner.v1", "kidsheld.v1"), saved.keys)
        assertFalse("SIXTH" in saved.toString())
        val other = aCorner()
        Base.withKidsCorner(other).restore(saved)
        assertFalse(other.settings.value.music)
        assertEquals(heldHere().progress.value.held(), other.progress.value.held())
        assertEquals(Step.FIRST, other.progress.value.size(Movement.WIPE, all).step)
    }

    @Test
    fun `a backup from before the holds restores the choices and leaves the holds alone`() {
        val old = Base.withKidsCorner(heldHere()).export() - "kidsheld.v1"
        val other = aCorner().apply { byHand("test") { it.set(find, Step.SECOND).hold(find, true) } }
        val before = other.progress.value
        Base.withKidsCorner(other).restore(old)
        assertFalse(other.settings.value.music)
        assertEquals(before, other.progress.value)
    }

    @Test
    fun `an app that does not know the holds passes over them`() {
        var choices: String? = null
        val older = Base.withExtra("kidscorner.v1", KidsCorner.TAG, "choices", read = { null }) { choices = it }
        older.restore(Base.withKidsCorner(heldHere()).export())
        assertEquals(false, choices?.let(KidsSettings::decode)?.music)
    }

    @Test
    fun `holds that cannot be read change nothing`() {
        val here = heldHere()
        val before = here.progress.value
        Base.withKidsCorner(here).restore(mapOf("kidsheld.v1" to """{"sizes":{"FLY":"THIRD"}}"""))
        assertEquals(before, here.progress.value)
        assertTrue(before.level(find).held)
    }
}
