package com.dewijones92.totum.labels

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.WorkerParameters
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.jobs.JobOutcome
import com.dewijones92.totum.jobs.PeriodicJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import kotlin.time.Duration.Companion.minutes

/** Android stops it when the charger or the Wi-Fi goes, and starts it again when both are back. */
class LabelsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as TotumApplication).container
        return JOB.run(container.lastRuns) {
            val labels = container.labelsWhileCharging ?: return@run JobOutcome.Skipped("not available here")
            withTimeoutOrNull(1.minutes) { container.playbackQueue.hydrated.first { it } }
                ?: return@run JobOutcome.Skipped("the queue is not read yet")
            labels.run()
        }
    }

    companion object {
        private val JOB = PeriodicJob(
            "labels",
            Duration.ofHours(1),
            NetworkType.UNMETERED,
            skipsUnderInstrumentation = true,
            whileCharging = true,
        )

        fun schedule(context: Context) = JOB.schedule(context, LabelsWorker::class.java)
    }
}
