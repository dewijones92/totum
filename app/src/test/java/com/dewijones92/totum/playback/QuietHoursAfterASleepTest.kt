package com.dewijones92.totum.playback

import com.dewijones92.totum.dailyalarms.WorkAppsSettings
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.workapps.InMemoryWorkAppsStore
import com.dewijones92.totum.workapps.WorkAppsQuiet
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class QuietHoursAfterASleepTest {

    @Test
    fun `a phone that slept past the start of quiet hours says so as soon as something plays`() = runTest {
        var asleep = Duration.ZERO
        val now = { Instant.parse("2026-11-09T12:00:00Z").plusMillis(currentTime).plus(asleep) }
        val workApps = WorkAppsQuiet(
            store = InMemoryWorkAppsStore(WorkAppsSettings(enabled = true)),
            accessGranted = { true },
            onChanged = {},
            clock = now,
            zone = { ZoneOffset.UTC },
        )
        val playing = MutableStateFlow<MediaItemId?>(null)
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch { quietHoursNow(workApps, playing, now).collect { seen += it } }
        runCurrent()
        assertEquals("noon on a Monday", listOf(false), seen)

        asleep = Duration.ofHours(7)
        playing.value = MediaItemId("ep")
        runCurrent()

        assertEquals(listOf(false, true), seen)
    }

    @Test
    fun `with nothing playing it still notices within five minutes`() = runTest {
        var asleep = Duration.ZERO
        val now = { Instant.parse("2026-11-09T12:00:00Z").plusMillis(currentTime).plus(asleep) }
        val workApps = WorkAppsQuiet(
            store = InMemoryWorkAppsStore(WorkAppsSettings(enabled = true)),
            accessGranted = { true },
            onChanged = {},
            clock = now,
            zone = { ZoneOffset.UTC },
        )
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch { quietHoursNow(workApps, MutableStateFlow(null), now).collect { seen += it } }
        runCurrent()

        asleep = Duration.ofHours(7)
        advanceTimeBy(Duration.ofMinutes(5).toMillis() + 1)
        runCurrent()

        assertEquals(listOf(false, true), seen)
    }
}
