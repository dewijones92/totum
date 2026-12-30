package com.dewijones92.totum.ui.common

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.dewijones92.totum.R
import com.dewijones92.totum.operations.Ended
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.tell.Teller

@Composable
fun TellOperationResults(operations: Operations, teller: Teller) {
    val context = LocalContext.current.applicationContext
    LaunchedEffect(operations, teller) {
        operations.ended.collect { ended ->
            if (ended.kind.toastsResult) teller.tell(resultMessage(context, ended))
        }
    }
}

/** Nothing found, or only a part of it, is not what was asked for: it is told as a failure, so it stays to be read. */
internal fun resultMessage(context: Context, ended: Ended): Message {
    val words = resultText(context, ended)
    val worked = when (val end = ended.end) {
        is OperationEnd.Done -> !end.partial
        is OperationEnd.Cancelled, OperationEnd.Replaced -> true
        is OperationEnd.Failed, is OperationEnd.NothingBecause, OperationEnd.Nothing -> false
    }
    return if (worked) Message.Plain(words, OPERATIONS) else Message.Failure(words, OPERATIONS)
}

private const val OPERATIONS = "ops"

fun resultText(context: Context, ended: Ended): String = when (val end = ended.end) {
    is OperationEnd.Done -> end.note?.let { "$it\n" }.orEmpty() + context.resources.getQuantityString(
        doneText(ended.kind, end.partial),
        end.count,
        end.count,
        ended.subject,
    )
    OperationEnd.Nothing -> context.getString(
        if (ended.kind == OperationKind.DISCOVER) R.string.ops_discover_nothing else R.string.ops_nothing,
        ended.subject,
    )
    is OperationEnd.NothingBecause -> if (ended.kind == OperationKind.SWITCH_OFF_TARGET) {
        end.why
    } else {
        nothingBecause(context, ended, end)
    }
    is OperationEnd.Failed -> context.getString(R.string.ops_failed, ended.subject, end.why)
    OperationEnd.Replaced -> context.getString(R.string.ops_replaced, ended.subject)
    is OperationEnd.Cancelled -> context.getString(
        stoppedText(ended.kind, end.playing),
        ended.subject,
    )
}

private fun nothingBecause(context: Context, ended: Ended, end: OperationEnd.NothingBecause): String =
    context.getString(
        when (ended.kind) {
            OperationKind.DISCOVER -> R.string.ops_discover_nothing_because
            OperationKind.TUNE_RADIO -> R.string.ops_tune_radio_nothing_because
            else -> R.string.ops_nothing_because
        },
        ended.subject,
        end.why,
    )

private fun stoppedText(kind: OperationKind, playing: Boolean): Int = when (kind) {
    OperationKind.TREAT -> R.string.ops_treat_stopped
    OperationKind.HOLD_PLACE -> R.string.ops_hold_place_stopped
    OperationKind.TUNE_RADIO -> R.string.ops_tune_radio_stopped
    OperationKind.LET_TV_IN -> R.string.ops_let_tv_in_stopped
    else -> if (playing) R.string.ops_cancelled_playing else R.string.ops_cancelled
}

@Suppress("CyclomaticComplexMethod")
private fun doneText(kind: OperationKind, partial: Boolean): Int = when (kind) {
    OperationKind.SHUFFLE_ARTIST, OperationKind.SHUFFLE_SOURCES, OperationKind.OPEN_PAGE, OperationKind.TASK,
    OperationKind.UPDATE, OperationKind.SONG_PARTS ->
        if (partial) R.plurals.ops_done_partial else R.plurals.ops_done
    OperationKind.DISCOVER -> R.plurals.ops_discover_done
    OperationKind.PREPARE_TORRENT -> R.plurals.ops_torrent_ready
    OperationKind.DOWNLOAD_BATCH -> if (partial) R.plurals.ops_downloaded_partial else R.plurals.ops_downloaded
    OperationKind.ASK -> R.plurals.ops_ask_done
    OperationKind.HOME_DOWNLOAD, OperationKind.HOME_UPLOAD -> R.plurals.ops_home_done
    OperationKind.SEND_TO_TARGET -> R.plurals.ops_send_done
    OperationKind.WAKE_TARGET -> R.plurals.ops_wake_done
    OperationKind.SWITCH_OFF_TARGET -> R.plurals.ops_switch_off_done
    OperationKind.IMPORT_PHOTOS -> R.plurals.ops_import_photos_done
    OperationKind.START_TARGET_APP -> R.plurals.ops_start_app_done
    OperationKind.TREAT -> R.plurals.ops_treat_done
    OperationKind.HOLD_PLACE -> R.plurals.ops_hold_place_done
    OperationKind.TUNE_RADIO -> R.plurals.ops_tune_radio_done
    OperationKind.SUBSCRIPTIONS_EXPORT -> R.plurals.ops_export_done
    OperationKind.LET_TV_IN -> R.plurals.ops_let_tv_in_done
}
