package com.dewijones92.totum.jobs

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.WorkerParameters
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

class MorningWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as TotumApplication).container
        val result = JOB.run(container.lastRuns) {
            val features = container.aiFeatures
            val state = features.morningStore.state.value
            val job = features.morningJob
            when {
                job == null -> JobOutcome.Skipped("no morning job in this container")
                !state.digest && !state.forYou -> JobOutcome.Skipped("the digest and For you are both switched off")
                else -> JobOutcome.Done(job.detail(job.runAndTell("scheduled")))
            }
        }
        val now = ZonedDateTime.now()
        val delay = aimed(now, untilNextMorningAfterARun(now), "after a run")
        JOB.rearm(applicationContext, MorningWorker::class.java, delay)
        return result
    }

    companion object {
        const val JOB_NAME = "morning"
        private val MORNING = LocalTime.of(7, 30)
        private val TOO_SOON = Duration.ofHours(1)
        private val JOB = PeriodicJob(
            JOB_NAME,
            Duration.ofDays(1),
            NetworkType.CONNECTED,
            skipsUnderInstrumentation = true,
        )

        fun schedule(context: Context) {
            val now = ZonedDateTime.now()
            JOB.schedule(context, MorningWorker::class.java, aimed(now, untilMorning(now), "first run"))
        }

        private fun aimed(now: ZonedDateTime, delay: Duration, why: String): Duration {
            Diag.log(
                "jobs",
                "dewidebug morning job aimed $why: $MORNING in ${now.zone}, so it fires at ${now.plus(delay)} " +
                    "[now=$now delay=${delay.toMinutes()} min]",
            )
            return delay
        }

        internal fun untilNextMorningAfterARun(now: ZonedDateTime = ZonedDateTime.now()): Duration {
            val today = morningOn(now, 0)
            val next = if (Duration.between(now, today) >= TOO_SOON) today else morningOn(now, 1)
            return Duration.between(now, next)
        }

        internal fun untilMorning(now: ZonedDateTime = ZonedDateTime.now()): Duration {
            val today = morningOn(now, 0)
            val next = if (now.isBefore(today)) today else morningOn(now, 1)
            return Duration.between(now, next)
        }

        private fun morningOn(now: ZonedDateTime, daysAhead: Long): ZonedDateTime =
            now.toLocalDate().plusDays(daysAhead).atTime(MORNING).atZone(now.zone)
    }
}
