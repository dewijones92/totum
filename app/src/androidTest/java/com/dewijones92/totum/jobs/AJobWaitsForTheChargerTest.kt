package com.dewijones92.totum.jobs

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.dewijones92.totum.support.DeviceRadios
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class AJobWaitsForTheChargerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val work = WorkManager.getInstance(context)

    @After
    fun tidy() {
        work.cancelUniqueWork(NAME).result.get()
        DeviceRadios.read("dumpsys battery reset")
    }

    @Test
    fun aJobForTheChargerStaysQuietOnTheBatteryAndRunsOnceItIsPluggedIn() {
        DeviceRadios.read("dumpsys battery unplug")
        PeriodicJob(NAME, Duration.ofHours(1), NetworkType.NOT_REQUIRED, whileCharging = true)
            .schedule(context, CountingWorker::class.java)

        val info = work.getWorkInfosForUniqueWork(NAME).get().single()
        assertTrue("${info.constraints}", info.constraints.requiresCharging())
        assertTrue("${info.constraints}", info.constraints.requiresBatteryNotLow())
        Thread.sleep(QUIET_MS)
        assertEquals("it ran on the battery", 0, runs.get())

        listOf("ac 1", "status 2", "level 100").forEach { DeviceRadios.read("dumpsys battery set $it") }
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (runs.get() == 0 && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
        val states = work.getWorkInfosForUniqueWork(NAME).get().map(WorkInfo::state)
        assertEquals("it did not run on the charger: $states", 1, runs.get())
    }

    class CountingWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result {
            runs.incrementAndGet()
            return Result.success()
        }
    }

    private companion object {
        const val NAME = "charger-job-test"
        const val QUIET_MS = 8_000L
        const val WAIT_MS = 90_000L
        const val POLL_MS = 200L
        val runs = AtomicInteger()
    }
}
