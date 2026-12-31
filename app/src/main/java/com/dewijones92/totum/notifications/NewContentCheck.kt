package com.dewijones92.totum.notifications

import android.content.Context
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.content.ContentRefresher
import com.dewijones92.totum.data.content.SourceUpdate
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.jobs.JobOutcome
import com.dewijones92.totum.jobs.foundInWords
import com.dewijones92.totum.live.LiveNoticeLabels
import com.dewijones92.totum.operations.OperationEnd
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * One check for new content, shared by the background worker and the "check now" action.
 *
 * Extracted because the two must never drift: a button that runs *nearly* the same code as the
 * six-hourly job is worse than no button, since it would prove the wrong thing. This holds the
 * whole decision — find, deliver, and only then advance the seen-state — and both callers do
 * nothing but map its [Outcome] onto their own vocabulary.
 *
 * Delivery and detection stay separate for the reason [ContentRefresher] already documents: a
 * run that cannot notify (permission ungranted, transient failure) must NOT quietly consume new
 * items into the seen-set, or they are lost for good.
 */
internal class NewContentCheck(
    private val refresher: ContentRefresher,
    /** The updates whose alerts are switched on. The rest is marked seen all the same (ADR 118). */
    private val wanted: (List<SourceUpdate>) -> List<SourceUpdate>,
    /** Returns true when the user was actually shown something. */
    private val notify: suspend (List<SourceUpdate>) -> Boolean,
) {
    /**
     * What a check did, in the caller's terms.
     *
     * Sealed and specific because the cases mean genuinely different things to a person:
     * nothing new is success, undelivered is usually a permission they can grant, and a throw is
     * a bug. Collapsing them to a boolean is what made "I never get notified" and "there was
     * nothing new" indistinguishable in the first place.
     */
    sealed interface Outcome {
        data class NothingNew(val failedSources: Int = 0) : Outcome
        data class Notified(
            val items: Int,
            val sources: Int,
            val failedSources: Int = 0,
            val alertsOff: Int = 0,
        ) : Outcome

        /** Found things, and alerts are switched off for every one of them. */
        data class AlertsOff(val items: Int, val failedSources: Int = 0) : Outcome

        /** Found things, could not tell anyone — most often `POST_NOTIFICATIONS` is ungranted. */
        data class Undelivered(val items: Int) : Outcome
        data class Failed(val error: Throwable) : Outcome
    }

    suspend fun run(): Outcome = runCatching { check() }.getOrElse { error ->
        if (error is CancellationException) throw error
        // The throwable, kept. This used to be discarded into a bare retry, so a job failing
        // every six hours for weeks left nothing to diagnose it with.
        Vitals.add("content.checkFailures")
        Diag.warn("content", "content check threw", error)
        Outcome.Failed(error)
    }

    private suspend fun check(): Outcome {
        val batch = refresher.findNewContent()
        currentCoroutineContext().ensureActive()
        if (batch.newContent.isEmpty()) {
            // Still advance the seen-state: this is the bootstrap and steady-state path.
            batch.markDelivered()
            Diag.log("content", "nothing new; seen-state advanced; ${batch.failedSources} source(s) could not be read")
            return Outcome.NothingNew(batch.failedSources)
        }
        val updates = wanted(batch.newContent)
        val items = updates.sumOf { it.items.size }
        val alertsOff = batch.newContent.sumOf { it.items.size } - items
        if (updates.isEmpty()) {
            batch.markDelivered()
            Diag.log("content", "found $alertsOff new item(s), all with their alerts off; seen-state advanced")
            return Outcome.AlertsOff(alertsOff, batch.failedSources)
        }
        if (!notify(updates)) {
            Vitals.add("content.undelivered")
            Diag.warn(
                "content",
                "found $items new item(s) but could NOT notify — most often POST_NOTIFICATIONS " +
                    "not granted; leaving them unseen to retry",
            )
            return Outcome.Undelivered(items)
        }
        batch.markDelivered()
        Diag.log(
            "content",
            "notified about $items new item(s) from ${updates.size} source(s); $alertsOff more have their alerts off",
        )
        return Outcome.Notified(items, updates.size, batch.failedSources, alertsOff)
    }
}

internal fun NewContentCheck.Outcome.end(said: String): OperationEnd = when (this) {
    is NewContentCheck.Outcome.NothingNew ->
        if (failedSources == 0) OperationEnd.Nothing else OperationEnd.NothingBecause(said)
    is NewContentCheck.Outcome.AlertsOff -> OperationEnd.NothingBecause(said)
    is NewContentCheck.Outcome.Notified -> OperationEnd.Done(items, partial = failedSources > 0)
    is NewContentCheck.Outcome.Undelivered, is NewContentCheck.Outcome.Failed -> OperationEnd.Failed(said)
}

internal fun NewContentCheck.Outcome.asJob(): JobOutcome = when (this) {
    is NewContentCheck.Outcome.NothingNew -> JobOutcome.Done(foundInWords(0, failedSources))
    is NewContentCheck.Outcome.AlertsOff -> JobOutcome.Done(foundInWords(items, failedSources) + ", alerts off")
    is NewContentCheck.Outcome.Notified ->
        JobOutcome.Done(
            foundInWords(items, failedSources) + if (alertsOff == 0) "" else ", $alertsOff more with alerts off",
        )
    // Both leave the items unseen deliberately, so the next run finds them again.
    is NewContentCheck.Outcome.Undelivered ->
        JobOutcome.Failed("$items new, but no notification could be shown", retry = true)
    is NewContentCheck.Outcome.Failed ->
        JobOutcome.Failed(error.message ?: error.javaClass.simpleName, retry = true)
}

/** The one check behind the six-hourly job and "Check for new content now". */
internal fun newContentCheckOf(container: AppContainer, context: Context): NewContentCheck {
    val notifier =
        NewContentNotifier(context, LiveNoticeLabels(context, container.liveStates, container.aiFeatures.spoilerShield))
    return NewContentCheck(
        refresher = container.contentRefresher,
        wanted = { it.wanted(container.appPreferences.settings.value) },
        notify = { notifier.notify(it) },
    )
}
