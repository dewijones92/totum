package com.dewijones92.totum.ui.common

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.Transfer
import com.dewijones92.totum.domain.TransferPhase
import com.dewijones92.totum.domain.TransferPlace
import com.dewijones92.totum.domain.formatBytes

@StringRes
internal fun placeWords(place: TransferPlace): Int = when (place) {
    TransferPlace.WEB -> R.string.transfer_place_web
    TransferPlace.PHONE -> R.string.transfer_place_phone
    TransferPlace.PI -> R.string.transfer_place_pi
}

@StringRes
private fun verbWords(transfer: Transfer): Int = when {
    transfer.from == TransferPlace.WEB -> R.string.transfer_verb_download
    transfer.to == TransferPlace.PI -> R.string.transfer_verb_upload
    else -> R.string.transfer_verb_copy
}

internal fun transferRoute(resources: Resources, transfer: Transfer): String = resources.getString(
    R.string.transfer_route,
    resources.getString(verbWords(transfer)),
    resources.getString(placeWords(transfer.from)),
    resources.getString(placeWords(transfer.to)),
)

internal fun sendingToPi(from: TransferPlace): Transfer = Transfer.running(from, TransferPlace.PI, null)

internal fun transferTitled(resources: Resources, transfer: Transfer, subject: String): String =
    resources.getString(R.string.transfer_titled, transferRoute(resources, transfer), subject)

internal fun transferText(resources: Resources, transfer: Transfer): String = when (transfer.phase) {
    TransferPhase.WAITING -> resources.getString(R.string.transfer_waiting, transferRoute(resources, transfer))
    TransferPhase.RUNNING -> runningText(resources, transfer)
    TransferPhase.FAILED -> resources.getString(
        R.string.transfer_failed,
        transferRoute(resources, transfer),
        transfer.reason.orEmpty(),
    )
}

private fun amountText(resources: Resources, transfer: Transfer): String {
    val route = transferRoute(resources, transfer)
    return transfer.percent?.let { resources.getString(R.string.transfer_percent, route, it) }
        ?: transfer.bytes?.let { resources.getString(R.string.transfer_received, route, formatBytes(it)) }
        ?: resources.getString(R.string.transfer_starting, route)
}

private fun runningText(resources: Resources, transfer: Transfer): String {
    val amount = amountText(resources, transfer)
    return transfer.hold?.let { heldText(resources, transferRoute(resources, transfer), amount, it) } ?: amount
}

private fun heldText(resources: Resources, route: String, amount: String, hold: DownloadPhase): String = when (hold) {
    DownloadPhase.Receiving -> amount
    DownloadPhase.BehindThePlayer -> resources.getString(R.string.transfer_saved_as_played, amount)
    is DownloadPhase.LookingUp -> resources.getString(R.string.transfer_looking_up, route)
    is DownloadPhase.WaitingForSlot ->
        if (hold.ahead == 0) {
            resources.getString(R.string.transfer_slot_next, route)
        } else {
            resources.getQuantityString(R.plurals.transfer_slot_ahead, hold.ahead, route, hold.ahead)
        }
    is DownloadPhase.WaitingForSignal ->
        keptText(resources, route, hold.bytesKept, R.string.transfer_signal, R.string.transfer_signal_kept)
    is DownloadPhase.WaitingForWifi ->
        keptText(resources, route, hold.bytesKept, R.string.transfer_wifi, R.string.transfer_wifi_kept)
    is DownloadPhase.RetryingIn -> retryText(resources, route, hold)
}

private fun retryText(resources: Resources, route: String, hold: DownloadPhase.RetryingIn): String {
    val at = clockTime(resources, hold.atMs)
    if (hold.bytesKept <= 0) {
        val plain = if (hold.toldToWait) R.string.transfer_told_to_wait_at else R.string.transfer_retry_at
        return resources.getString(plain, route, at)
    }
    val withBytes = if (hold.toldToWait) R.string.transfer_told_to_wait_at_kept else R.string.transfer_retry_at_kept
    return resources.getString(withBytes, route, at, formatBytes(hold.bytesKept))
}

private fun keptText(
    resources: Resources,
    route: String,
    bytesKept: Long,
    @StringRes plain: Int,
    @StringRes withBytes: Int,
): String = if (bytesKept > 0) {
    resources.getString(withBytes, route, formatBytes(bytesKept))
} else {
    resources.getString(plain, route)
}

@Composable
internal fun transferText(transfer: Transfer): String = transferText(LocalResources.current, transfer)
