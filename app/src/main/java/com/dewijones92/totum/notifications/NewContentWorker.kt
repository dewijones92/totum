package com.dewijones92.totum.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.WorkerParameters
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.jobs.BackgroundCheck
import com.dewijones92.totum.jobs.PeriodicJob
import java.time.Duration

/**
 * Periodically refreshes every subscription (both pillars) and notifies the user
 * of genuinely-new content. All the pillar logic lives behind
 * [com.dewijones92.totum.di.AppContainer.contentRefresher]; this worker only
 * wires that seam to WorkManager and the notifier.
 */
public class NewContentWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as TotumApplication).container
        return JOB.run(container.lastRuns) {
            newContentCheckOf(container, applicationContext).run().asJob()
        }
    }

    public companion object {
        internal val JOB = PeriodicJob(BackgroundCheck.NEW_CONTENT.job, Duration.ofHours(6), NetworkType.CONNECTED)

        /** Schedules the periodic refresh, keeping any already-scheduled instance. */
        public fun schedule(context: Context) = JOB.schedule(context, NewContentWorker::class.java)
    }
}
