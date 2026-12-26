package com.dewijones92.totum.ui.common

import android.content.Context
import android.widget.Toast
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.queue.QueueSavePausedReason
import com.dewijones92.totum.queue.ReachedOn
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun QueueNoticeToasts(queue: PlaybackQueue, goBack: (QueueNotice.CarriedOn) -> Unit = {}) {
    val context = LocalContext.current
    val offers = LocalSnackbarOffers.current
    val moveUp = stringResource(R.string.queue_move_up)
    val back by rememberUpdatedState(goBack)
    LaunchedEffect(queue, offers, moveUp) {
        queue.notices.collect { notice ->
            val message = context.noticeMessage(notice)
            if (notice is QueueNotice.AlreadyQueued && notice.canMoveUp && offers != null) {
                Diag.log("ui", "snackbar: $message")
                offers.offer(message, moveUp, "queue", SnackbarDuration.Long) {
                    queue.moveUp(notice.item)
                }
            } else if (notice is QueueNotice.CarriedOn && notice.from != null && offers != null) {
                offers.offer(message, context.backLabel(notice.from), "queue", SnackbarDuration.Long) { back(notice) }
            } else {
                Diag.log("ui", "toast: $message")
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }
}

private fun Context.alreadyQueuedMessage(notice: QueueNotice.AlreadyQueued): String = getString(
    when {
        notice.playing -> R.string.notice_already_playing
        notice.next -> R.string.notice_already_next
        else -> R.string.notice_already_queued
    },
    ItemShields.titleOf(notice.item.item),
    notice.position,
)

private fun Context.movedNextMessage(notice: QueueNotice.MovedNext): String {
    val title = ItemShields.titleOf(notice.item.item)
    return if (notice.from == notice.to) {
        getString(R.string.notice_moved_next_stays, title, notice.to)
    } else {
        getString(R.string.notice_moved_next, title, notice.from, notice.to)
    }
}

private fun Context.carriedOnMessage(notice: QueueNotice.CarriedOn): String {
    val at = formatClock(notice.positionMs.milliseconds)
    val from = notice.from ?: return getString(R.string.notice_carried_on, at)
    return from.playsOn?.let { getString(R.string.notice_carried_on_there, at, it.label, from.device) }
        ?: getString(R.string.notice_carried_on_from_device, at, from.device)
}

internal fun Context.backLabel(from: ReachedOn): String? =
    from.insteadMs?.let { getString(R.string.notice_carried_on_instead, formatClock(it.milliseconds)) }

internal fun Context.noticeMessage(notice: QueueNotice): String = when (notice) {
    is QueueNotice.RepeatOneOff -> getString(R.string.notice_repeat_one_off, notice.groupTitle)
    is QueueNotice.CarriedOn -> carriedOnMessage(notice)
    is QueueNotice.AlreadyQueued -> alreadyQueuedMessage(notice)
    is QueueNotice.MovedNext -> movedNextMessage(notice)
    is QueueNotice.NothingToExplore ->
        getString(
            if (notice.afterAFilm) R.string.notice_nothing_to_explore_film else R.string.notice_nothing_to_explore
        )
    is QueueNotice.SomeAlreadyQueued ->
        resources.getQuantityString(R.plurals.notice_some_already_queued, notice.count, notice.count)
    is QueueNotice.BeyondThisDevice -> warningWords(notice.limit)
    is QueueNotice.PictureSteppedDown -> getString(R.string.notice_picture_stepped_down, notice.rungText)
    is QueueNotice.WouldNotPlayThere -> getString(
        R.string.notice_would_not_play_there,
        ItemShields.titleOf(notice.item.item),
        nameOfTv(notice.device),
        notice.reason,
    )
    is QueueNotice.StaysWithoutItsPicture -> staysAsSoundMessage(notice)
    is QueueNotice.NoScreenThere -> modeWords(listen = false, notice.on)
    is QueueNotice.SavePaused -> savePausedMessage(notice.reason)
}

private fun Context.staysAsSoundMessage(notice: QueueNotice.StaysWithoutItsPicture): String {
    val title = ItemShields.titleOf(notice.item.item)
    val device = notice.device ?: return getString(R.string.notice_stays_without_its_picture_here, title)
    return getString(R.string.notice_stays_without_its_picture, title, device)
}

private fun Context.nameOfTv(name: String?): String = name ?: getString(R.string.cast_strip_unnamed_device)

private fun Context.savePausedMessage(reason: QueueSavePausedReason): String = when (reason) {
    is QueueSavePausedReason.TimedOut -> getString(R.string.notice_queue_load_timed_out)
    is QueueSavePausedReason.LoadFailed -> getString(R.string.notice_queue_load_failed, reason.detail)
    is QueueSavePausedReason.SaveFailed -> getString(R.string.notice_queue_save_failed, reason.detail)
}
