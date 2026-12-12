package com.dewijones92.totum.jobs

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.queue.TidyUndoStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

class QueueTidyFreeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as TotumApplication).container
        Diag.log("jobs", "dewidebug $JOB_NAME starting: the undo window of the weekly tidy-up is over")
        if (!container.appPreferences.settings.value.tidyQueue) {
            container.queueTidy.discardFrees("tidy-up switched off in Settings")
            Diag.log("jobs", "dewidebug $JOB_NAME skipped: the tidy-up is switched off in Settings, nothing freed")
            return Result.success()
        }
        val loaded = withTimeoutOrNull(HYDRATE_WAIT_MS) { container.playbackQueue.hydrated.first { it } }
        if (loaded == null) {
            Diag.warn("jobs", "dewidebug $JOB_NAME: the queue had not loaded yet, so nothing is freed; trying again")
            return Result.retry()
        }
        val freed = container.queueTidy.commitFrees("the undo window is over")
        Diag.log("jobs", "dewidebug $JOB_NAME done: $freed played download(s) freed")
        return Result.success()
    }

    companion object {
        const val JOB_NAME = "queue-tidy-free"
        private const val HYDRATE_WAIT_MS = 30_000L

        fun scheduleAfterUndoWindow(context: Context) {
            val request = OneTimeWorkRequestBuilder<QueueTidyFreeWorker>()
                .setInitialDelay(TidyUndoStore.UNDO_WINDOW_MS, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(JOB_NAME, ExistingWorkPolicy.REPLACE, request)
            Diag.log(
                "jobs",
                "dewidebug $JOB_NAME scheduled in ${TidyUndoStore.UNDO_WINDOW_MS / MS_PER_MINUTE} min",
            )
        }

        private const val MS_PER_MINUTE = 60_000L
    }
}
