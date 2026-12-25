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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Duration

class NewUploadsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as TotumApplication).container
        return JOB.run(container.lastRuns) {
            newUploadsRun(
                check = { container.newUploads.check("every $INTERVAL_HOURS h") },
                freshen = { freshenChannels(container, "new-uploads job, every $INTERVAL_HOURS h") },
                longOnes = { container.longOnes?.refresh("new-uploads job, every $INTERVAL_HOURS h") },
            )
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

internal suspend fun newUploadsRun(
    check: suspend () -> Unit,
    freshen: suspend () -> Unit,
    longOnes: suspend () -> LongOnesRun?,
): JobOutcome {
    check()
    unlessStopped("channel freshen from the new-uploads job failed", freshen)
    val run = unlessStopped("refresh from the new-uploads job failed", longOnes)
    return JobOutcome.Done((run as? LongOnesRun.Done)?.let { "${it.chosen} long one(s) ready" }.orEmpty())
}

private suspend fun <T> unlessStopped(failed: String, work: suspend () -> T): T? =
    runCatching { work() }.onFailure {
        currentCoroutineContext().ensureActive()
        Diag.warn("longones", failed, it)
    }.getOrNull()
