package com.dewijones92.totum.uploads

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.WorkerParameters
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.jobs.BackgroundCheck
import com.dewijones92.totum.jobs.JobOutcome
import com.dewijones92.totum.jobs.LastRuns
import com.dewijones92.totum.jobs.PeriodicJob
import com.dewijones92.totum.jobs.foundInWords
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
            BackgroundCheck.NEW_UPLOADS.job,
            Duration.ofHours(INTERVAL_HOURS),
            NetworkType.UNMETERED,
            skipsUnderInstrumentation = true,
        )

        fun schedule(context: Context) = JOB.schedule(context, NewUploadsWorker::class.java)
    }
}

internal fun UploadsReport.inWords(): String = foundInWords(added, unread = failed.size)

internal fun LastRuns.uploadsOnOpening(report: UploadsReport) =
    lookedOnOpening(BackgroundCheck.NEW_UPLOADS.job, report.inWords(), isNew = report.added > 0)

internal suspend fun newUploadsRun(
    check: suspend () -> UploadsReport,
    freshen: suspend () -> Unit,
    longOnes: suspend () -> LongOnesRun?,
): JobOutcome {
    val found = check().inWords()
    unlessStopped("channel freshen from the new-uploads job failed", freshen)
    val run = unlessStopped("refresh from the new-uploads job failed", longOnes)
    return JobOutcome.Done(found + (run as? LongOnesRun.Done)?.let { ", 🧘 long ones ready: ${it.chosen}" }.orEmpty())
}

private suspend fun <T> unlessStopped(failed: String, work: suspend () -> T): T? =
    runCatching { work() }.onFailure {
        currentCoroutineContext().ensureActive()
        Diag.warn("longones", failed, it)
    }.getOrNull()
