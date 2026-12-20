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
import com.dewijones92.totum.video.AccountSubscriptions
import kotlinx.coroutines.flow.first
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
    ): Boolean {
        if (!isRequest(intent)) return false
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

    suspend fun buildJson(container: AppContainer): String {
        val podcasts = container.podcastRepository.observeSubscriptions().first()
        val channels = awaitChannels(container.accountSubscriptions)
        Diag.log("subs", "subscriptions export built: podcasts=${podcasts.size} channels=${channels.size}")
        return SubscriptionsJsonExporter().export(podcasts, channels)
    }

    /**
     * The account's channels are read live from YouTube in the background (see
     * [AccountSubscriptions]), so an export taken before the first load lands
     * would silently miss every channel. Make sure a load is running and give
     * it a bounded chance to finish, then take whatever the list holds: signed
     * out, no load ever completes and the channels are simply empty — which is
     * the truth, arrived at by waiting rather than by racing.
     */
    internal suspend fun awaitChannels(account: AccountSubscriptions): List<MediaSource.VideoChannel> {
        account.refresh()
        withTimeoutOrNull(CHANNEL_LOAD_WAIT_MS) { account.loaded.first { it } }
        return account.channels.value
    }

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
 * How long an export waits for the account's channel list before going with
 * what it has. A cold fetch of a large subscription list is the slow case this
 * covers (a ~1,600-channel list has been seen taking ~20s); once loaded, the
 * wait returns at once.
 */
private const val CHANNEL_LOAD_WAIT_MS = 30_000L
