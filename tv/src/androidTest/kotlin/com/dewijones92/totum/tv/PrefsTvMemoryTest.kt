package com.dewijones92.totum.tv

import android.content.Context
import androidx.core.content.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.tv.HomeKey
import com.dewijones92.totum.playback.cast.tv.PairedPhone
import com.dewijones92.totum.playback.cast.tv.TvVisit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrefsTvMemoryTest {
    private val prefs = InstrumentationRegistry.getInstrumentation().targetContext
        .getSharedPreferences("totum-tv-memory-test", Context.MODE_PRIVATE)
    private var changes = 0

    private fun openedAgain() = PrefsTvMemory(prefs) { changes++ }

    @After
    fun tidy() = prefs.edit { clear() }

    @Test
    fun aPhoneFromBeforeVisitsIsKnownAndStays() {
        prefs.edit { putString("phones", """[{"id":"old","name":"An old phone","secret":"its secret"}]""") }

        val phone = openedAgain().phones().single()

        assertEquals("its secret", phone.secret)
        assertEquals(null, phone.visit)
    }

    @Test
    fun aVisitIsKeptWithItsTimesAndOnlyAPhoneThatIsKnownIsRenewed() {
        openedAgain().keep(PairedPhone("a", "A phone", "secret a", TvVisit(beganMs = 1, usedMs = 2)))
        openedAgain().keep(PairedPhone("b", "B phone", "secret b"))
        assertEquals(listOf(TvVisit(1, 2), null), openedAgain().phones().map { it.visit })

        openedAgain().renew("a") { PairedPhone("a", "A phone", "secret a", TvVisit(beganMs = 1, usedMs = 9)) }
        assertEquals("the use of a visit starts nothing on the TV", 2, changes)
        openedAgain().forget("a")
        openedAgain().renew("a") { PairedPhone("a", "A phone", "secret a", TvVisit(1)) }

        assertEquals(listOf("b"), openedAgain().phones().map { it.id })
        assertEquals(3, changes)
    }

    @Test
    fun whatOpensHomeIsKeptWithThePhoneAndGoesWithIt() {
        openedAgain().keep(PairedPhone("a", "A phone", "secret a"))
        val key = HomeKey.of("https://home.test", "a-token-made-for-this-test")!!
        openedAgain().renew("a") { PairedPhone(it.id, it.name, it.secret, it.visit, key) }

        val kept = openedAgain().phones().single().home!!
        assertEquals(key.address to key.token, kept.address to kept.token)

        openedAgain().forget("a")
        assertEquals(false, "a-token-made-for-this-test" in prefs.all.toString())
    }

    @Test
    fun aVisitThatLostItsTimesIsOver() {
        val phone = """{"id":"a","name":"A","secret":"s","visit":{"began":"nonsense"}}"""
        prefs.edit { putString("phones", "[$phone]") }

        assertEquals(TvVisit(0, 0), openedAgain().phones().single().visit)
    }
}
