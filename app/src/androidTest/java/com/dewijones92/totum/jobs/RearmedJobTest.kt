package com.dewijones92.totum.jobs

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration

@RunWith(AndroidJUnit4::class)
class RearmedJobTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val work = WorkManager.getInstance(context)
    private val job = PeriodicJob(NAME, Duration.ofDays(1), NetworkType.NOT_REQUIRED)

    @After
    fun tidy() {
        work.cancelUniqueWork(NAME).result.get()
    }

    @Test
    fun aJobThatHasRunIsNextRunWhenItWasRearmedFor() {
        job.schedule(context, QuietWorker::class.java)
        waitFor("the first run never finished") { it.state == WorkInfo.State.ENQUEUED && nextRunIn(it) > FIVE_HOURS }

        job.rearm(context, QuietWorker::class.java, FIVE_HOURS)

        waitFor("the next run is not in five hours") {
            nextRunIn(it) in FIVE_HOURS.minusMinutes(5)..FIVE_HOURS.plusMinutes(1)
        }
    }

    private fun nextRunIn(info: WorkInfo): Duration =
        Duration.ofMillis(info.nextScheduleTimeMillis - System.currentTimeMillis())

    private fun waitFor(why: String, wanted: (WorkInfo) -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        var last = emptyList<WorkInfo>()
        while (System.currentTimeMillis() < deadline) {
            last = work.getWorkInfosForUniqueWork(NAME).get()
            if (last.any(wanted)) return
            Thread.sleep(POLL_MS)
        }
        assertTrue("$why: ${last.map { "${it.state} next in ${nextRunIn(it)}" }}", last.any(wanted))
    }

    class QuietWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result = Result.success()
    }

    private companion object {
        const val NAME = "rearmed-job-test"
        const val WAIT_MS = 60_000L
        const val POLL_MS = 200L
        val FIVE_HOURS: Duration = Duration.ofHours(5)
    }
}
