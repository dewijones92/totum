package com.dewijones92.totum.playback

import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.Vitals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@UnstableApi
class ARefusedForegroundStartIsInTheTrailTest {

    @Before
    fun clean() {
        Breadcrumbs.clear()
        Vitals.clear()
    }

    @Test
    fun `each refusal is logged with its number and the facts of that moment, and counted`() {
        var facts = "wants to play=true"
        val refusals = ForegroundRefusals { facts }

        refusals.onForegroundServiceStartNotAllowedException()
        facts = "wants to play=false"
        refusals.onForegroundServiceStartNotAllowedException()

        val said = Breadcrumbs.snapshot().map { it.message }.filter { "refused to start the playback service" in it }
        assertEquals(2, said.size)
        assertTrue(said[0], said[0].endsWith("[time 1 since the service was created; wants to play=true]"))
        assertTrue(said[1], said[1].endsWith("[time 2 since the service was created; wants to play=false]"))
        assertEquals("2", Vitals.snapshot()["playback.foregroundStartRefused"])
    }
}
