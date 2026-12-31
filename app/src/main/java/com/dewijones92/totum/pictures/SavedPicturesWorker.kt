package com.dewijones92.totum.pictures

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.WorkerParameters
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.jobs.BackgroundCheck
import com.dewijones92.totum.jobs.JobOutcome
import com.dewijones92.totum.jobs.PeriodicJob
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

class SavedPicturesWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as TotumApplication).container
        return JOB.run(container.lastRuns) {
            val pictures = container.pictures ?: return@run JobOutcome.Skipped("this build keeps no pictures")
            val done = withTimeoutOrNull(LONGEST_MS) { pictures.awaitSettled() } != null
            val how = if (done) "" else "still going after ${LONGEST_MS / MS_PER_MINUTE} min; "
            JobOutcome.Done(how + pictures.diagnostics()["pictures.downloadedItems"].orEmpty())
        }
    }

    companion object {
        private const val INTERVAL_HOURS = 2L
        private const val MS_PER_MINUTE = 60_000L
        private const val LONGEST_MS = 8 * MS_PER_MINUTE
        private val JOB = PeriodicJob(
            BackgroundCheck.SAVED_PICTURES.job,
            Duration.ofHours(INTERVAL_HOURS),
            NetworkType.UNMETERED,
            skipsUnderInstrumentation = true,
        )

        fun schedule(context: Context) = JOB.schedule(context, SavedPicturesWorker::class.java)
    }
}
