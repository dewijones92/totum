package com.dewijones92.totum.uploads

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.WorkerParameters
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.jobs.JobOutcome
import com.dewijones92.totum.jobs.PeriodicJob
import com.dewijones92.totum.longones.LongOnesRun
import com.dewijones92.totum.longones.freshenChannels
import java.time.Duration

class NewUploadsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as TotumApplication).container
        return JOB.run(container.lastRuns) {
            container.newUploads.check("every $INTERVAL_HOURS h")
            runCatching { freshenChannels(container, "new-uploads job, every $INTERVAL_HOURS h") }
                .onFailure { Diag.warn("longones", "channel freshen from the new-uploads job failed", it) }
            val longOnes = runCatching { container.longOnes?.refresh("new-uploads job, every $INTERVAL_HOURS h") }
                .onFailure { Diag.warn("longones", "refresh from the new-uploads job failed", it) }
                .getOrNull()
            JobOutcome.Done((longOnes as? LongOnesRun.Done)?.let { "${it.chosen} long one(s) ready" }.orEmpty())
        }
    }

    companion object {
        private const val INTERVAL_HOURS = 2L
        private val JOB = PeriodicJob(
            "new-uploads",
            Duration.ofHours(INTERVAL_HOURS),
            NetworkType.UNMETERED,
            skipsUnderInstrumentation = true,
        )

        fun schedule(context: Context) = JOB.schedule(context, NewUploadsWorker::class.java)
    }
}
