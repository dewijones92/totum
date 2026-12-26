package com.dewijones92.totum.subscriptions

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import com.dewijones92.totum.R
import com.dewijones92.totum.ShareArrival
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.importexport.SubscriptionsJsonExporter
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.innertube.subscriptions.SubscriptionsResult
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.showing
import com.dewijones92.totum.video.AccountSubscriptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "What am I subscribed to?", asked from outside the app: the `totum://subscriptions`
 * deep link, or an intent with [ACTION_EXPORT_SUBSCRIPTIONS].
 *
 * The answer is built as JSON ([SubscriptionsJsonExporter] — podcasts from the local
 * store, YouTube channels from the signed-in account) and offered through the share
 * sheet, the same way the app shares anything else. That is the whole privacy story:
 * the list is assembled on-device, in memory, and goes nowhere until the user picks
 * a destination in the sheet. Nothing is written to disk, and the diagnostics log
 * records only counts — never titles or URLs.
 */
object SubscriptionsExport {
    const val ACTION_EXPORT_SUBSCRIPTIONS = "com.dewijones92.totum.EXPORT_SUBSCRIPTIONS"

    fun isRequest(intent: Intent): Boolean =
        intent.action == ACTION_EXPORT_SUBSCRIPTIONS ||
            (intent.data?.scheme == "totum" && intent.data?.host == "subscriptions")

    /**
     * Answers an export request from MainActivity's not-a-link chain: like the
     * search link it is not something to play, so it is consumed there rather
     * than falling through to the share pipeline. [arrival] is the activity's
     * replay verdict; a replayed request is consumed without exporting again.
     * [offer] builds the JSON and offers it through the share sheet — the
     * activity's part, since building needs its scope and sharing its window.
     * Returns true when the intent was an export request, replayed or not.
     */
    internal fun handle(
        intent: Intent,
        via: String,
        arrival: () -> ShareArrival,
        offer: () -> Unit,
        onConsumed: () -> Unit,
    ): Boolean = handle(isRequest(intent), via, arrival, offer, onConsumed)

    /**
     * The verdict half of [handle], split from the intent so the tests can drive it:
     * an [Intent] cannot be built in a JVM unit test, but whether a request is fresh,
     * replayed or not an export at all decides everything this feature does at intake,
     * and that decision is plain Kotlin.
     */
    internal fun handle(
        isExportRequest: Boolean,
        via: String,
        arrival: () -> ShareArrival,
        offer: () -> Unit,
        onConsumed: () -> Unit,
    ): Boolean {
        if (!isExportRequest) return false
        val verdict = arrival()
        if (verdict != ShareArrival.FRESH) {
            Diag.log("subs", "ignored a replayed subscriptions export request [${verdict.why}; via=$via]")
            return true
        }
        Diag.log("subs", "subscriptions export requested via $via")
        offer()
        // Consumed, so a process restart cannot offer the same export again.
        onConsumed()
        return true
    }

    /**
     * The kid lock confines the phone to a video; an external request must not put the share
     * chooser over that, so the lock is checked before the work starts and again before the
     * chooser is offered — it can engage during the (bounded) channel wait in between. Kid TV
     * plays on the TV and leaves the phone the adult's, so it refuses nothing.
     */
    internal fun offerUnlessLocked(
        lock: KidLock,
        scope: CoroutineScope,
        build: suspend () -> String,
        share: (String) -> Unit,
    ) {
        if (lock.locked.value) return Diag.log("subs", "subscriptions export refused: the phone is kid locked")
        scope.launch {
            val json = build()
            if (lock.locked.value) {
                Diag.log(
                    "subs",
                    "the phone was kid locked while the subscriptions export was being prepared — " +
                        "the share sheet was not offered",
                )
            } else {
                share(json)
            }
        }
    }

    /**
     * Builds the document through the Operations seam: the channel wait below can
     * hold this for up to [CHANNEL_LOAD_WAIT_MS] on a cold, large account, and an
     * async operation the user started shows itself in the progress strip — what
     * it is, and Cancel — rather than leaving a silent gap before the share sheet.
     * It runs as [OperationKind.SUBSCRIPTIONS_EXPORT], whose end the result toast
     * reports (unlike a plain TASK): a build that fails must not be silent, and
     * neither must one the user cancels from the strip — the share sheet simply
     * never appearing is not a result.
     */
    suspend fun buildJson(container: AppContainer): String =
        container.operations.showing(OPERATION_KEY, OPERATION_SUBJECT, OperationKind.SUBSCRIPTIONS_EXPORT) {
            val podcasts = container.podcastRepository.observeSubscriptions().first()
            val channels = awaitChannels(container.accountSubscriptions)
            Diag.log("subs", "subscriptions export built: podcasts=${podcasts.size} channels=${channels.size}")
            SubscriptionsJsonExporter().export(podcasts, channels)
        }

    /**
     * The account's channels are read live from YouTube in the background (see
     * [AccountSubscriptions]), so an export taken before a load lands would
     * silently miss channels. Ask for a load and give THAT load — the one
     * [AccountSubscriptions.refresh] started or joined — a bounded chance to
     * finish. Waiting on the load itself, rather than on the "loaded once" flag,
     * matters twice over: a first load that fails settles the wait instead of
     * burning the whole bound, and a refresh running over an already-loaded list
     * is waited out instead of the export quietly handing over the previous list.
     *
     * What comes back must be a list the export can stand over, because the
     * document leaves the device with whoever the user shares it with. So a load
     * that FAILED, or one still running when the bound runs out, fails the whole
     * export ([ExportException]) rather than completing it around a missing or
     * half-arrived list — the user hears why, and a retry once the list has
     * landed succeeds. The same goes for a list that only PARTLY loaded (a fetch
     * keeps the pages that worked when a later one fails, and serves them to
     * the UI marked partial), a list that turns out to belong to a
     * different sign-in session than the one now holding the account, or one
     * that has never landed at all. Signed out is none of those: the load
     * settles at once on an empty list, which is the truth, arrived at by
     * waiting rather than by racing. Cancelling the wait (from the progress
     * strip) leaves the load itself running; it is the account's, not ours.
     * The same wait covers a subscription write still in flight: the list
     * holds its membership optimistically, and an export taken before YouTube
     * answers would hand over a change that may yet be refused.
     */
    internal suspend fun awaitChannels(
        account: AccountSubscriptions,
        waitMs: Long = CHANNEL_LOAD_WAIT_MS,
    ): List<MediaSource.VideoChannel> {
        // Every refusal is gathered into [refusal] and thrown once at the end: the
        // export still fails with the first reason that applies, in the order the
        // checks run, and the function's throw count stays where detekt allows.
        var refusal: ExportException? = null
        val load = account.refresh()
        if (load == null) {
            Diag.log("subs", "export: the channel list is fresh — no load to wait for")
        } else {
            when (val outcome = withTimeoutOrNull(waitMs) { load.await() }) {
                null -> refusal = ExportException(
                    "the channel list did not finish loading inside ${waitMs}ms — " +
                        "the export was not made; try again in a moment",
                )
                is SubscriptionsResult.Failure -> refusal = ExportException(
                    "the channel list could not be loaded (${outcome.detail}) — the export was not made",
                )
                SubscriptionsResult.SignedOut ->
                    Diag.log("subs", "export: the channel load found no live session — no channels to export")
                is SubscriptionsResult.Success ->
                    if (outcome.complete) {
                        Diag.log("subs", "export: the channel load the export asked for has finished")
                    } else {
                        refusal = ExportException(
                            "the channel list only partly loaded — the export was not made; try again in a moment",
                        )
                    }
            }
        }
        if (refusal == null) {
            // The list carries a subscription write's membership optimistically
            // from the moment the user toggles, before YouTube has answered.
            // Handing the list over while a write is unanswered would present
            // an unconfirmed change as the account's inventory — and if the
            // write then fails, the document already handed over is wrong in a
            // way no later correction can reach. So the export waits for the
            // writes to settle, on the same bound as the load: better no
            // export than one built on a change YouTube may be about to refuse.
            val writesSettled = withTimeoutOrNull(waitMs) {
                account.writesInFlight.first { it == 0 }
            }
            if (writesSettled == null) {
                refusal = ExportException(
                    "a subscription change is still being confirmed — the export was not made; " +
                        "try again in a moment",
                )
            }
        }
        if (refusal == null) refusal = staleListRefusal(account)
        if (refusal == null && account.writesInFlight.value != 0) {
            // The settled-writes wait above ran BEFORE the session read inside
            // [staleListRefusal], and that read suspends — token storage
            // switches dispatchers — so a write can begin while it is parked:
            // after the wait has already passed, and too late for the wait to
            // see. The wait's question is therefore asked once more at the
            // snapshot itself, so the list handed over never carries a change
            // YouTube has not answered.
            refusal = ExportException(
                "a subscription change is still being confirmed — the export was not made; " +
                    "try again in a moment",
            )
        }
        if (refusal != null) throw refusal
        return account.channels.value
    }

    /**
     * Why the list now sitting on [account] cannot go into an export, or null when
     * it can: the account signed out from under a list that is not empty, no load
     * has landed at all, the list belongs to a different sign-in session than
     * the one now holding the account, or the list only partly loaded. Signed out
     * with an empty list is none of these — that list is the truth about a
     * signed-out account.
     */
    private suspend fun staleListRefusal(account: AccountSubscriptions): ExportException? {
        val session = account.currentSessionStamp()
        return when {
            session == null && account.channels.value.isNotEmpty() -> ExportException(
                "the account signed out while the export was being prepared — the export was not made; try again",
            )
            session != null && !account.loaded.value -> ExportException(
                "the channel list has not loaded — the export was not made; try again in a moment",
            )
            session != null && account.channelsSession != session -> ExportException(
                "the signed-in account changed while the export was being prepared — " +
                    "the export was not made; try again",
            )
            session != null && !account.channelsComplete -> ExportException(
                "the channel list only partly loaded — the export was not made; try again in a moment",
            )
            else -> null
        }
    }

    /** The export was refused rather than built; the message is the user-facing reason. */
    internal class ExportException(message: String) : Exception(message)

    fun share(activity: Activity, json: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Totum subscriptions (JSON)")
            .putExtra(Intent.EXTRA_TEXT, json)
        val chooser = Intent.createChooser(send, activity.resources.getString(R.string.share_chooser_title))
        try {
            activity.startActivity(chooser)
            Diag.log("subs", "subscriptions export offered through the share sheet (${json.length} chars)")
        } catch (e: ActivityNotFoundException) {
            Diag.warn("subs", "no app could take the subscriptions export", e)
            Toast.makeText(activity, activity.getString(R.string.share_no_app), Toast.LENGTH_SHORT).show()
        }
    }
}

/**
 * How long an export waits for the account's channel list before failing
 * rather than exporting without it. A cold fetch of a large subscription list
 * is the slow case this covers (a ~1,600-channel list has been seen taking
 * ~20s); once loaded, the wait returns at once.
 */
private const val CHANNEL_LOAD_WAIT_MS = 30_000L

/** The export's identity in the progress strip while its document is built. */
private const val OPERATION_KEY = "subscriptions-export"
private const val OPERATION_SUBJECT = "📤 Preparing the subscriptions export"
