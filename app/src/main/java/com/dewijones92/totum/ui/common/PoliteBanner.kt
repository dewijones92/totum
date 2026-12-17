package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.update.UpdateStatus
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.navigation.TopLevelDestination
import com.dewijones92.totum.polite.Politeness
import com.dewijones92.totum.queue.DownloadRoom
import com.dewijones92.totum.ui.queue.PlayOnRow
import com.dewijones92.totum.video.PlatformVideoCodecSupport
import com.dewijones92.totum.video.reach
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun PoliteBanner(politeness: Politeness, signedIn: Boolean, padStatusBar: Boolean, modifier: Modifier = Modifier) {
    val slowDown by politeness.gate.slowDown.collectAsStateWithLifecycle()
    val botUntil by politeness.botBackOff.until.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(slowDown, botUntil) {
        while (true) {
            now = System.currentTimeMillis()
            delay(REFRESH_MS)
        }
    }
    val slow = slowDown?.takeIf { it.untilMs > now }
    val bot = botUntil?.takeIf { it > now }
    val (title, detail) = when {
        slow != null -> stringResource(R.string.polite_slow_down_title) to
            stringResource(R.string.polite_slow_down_detail, clock(slow.untilMs), slow.reason)
        bot != null && signedIn -> stringResource(R.string.polite_bot_title) to
            stringResource(R.string.polite_bot_detail, clock(bot))
        bot != null -> stringResource(R.string.polite_bot_signed_out_title) to
            stringResource(R.string.polite_bot_signed_out_detail)
        else -> return
    }
    StatusBanner(title, listOf(detail), POLITE_BANNER_TAG, padStatusBar, modifier = modifier)
}

@Composable
fun DownloadRoomBanner(paused: DownloadRoom?, padStatusBar: Boolean, modifier: Modifier = Modifier) {
    if (paused == null) return
    StatusBanner(
        title = stringResource(R.string.auto_downloads_paused_for_room, paused.freeText, paused.floorText),
        lines = listOf(stringResource(R.string.auto_downloads_paused_for_room_detail)),
        tag = DOWNLOAD_ROOM_BANNER_TAG,
        padStatusBar = padStatusBar,
        modifier = modifier,
    )
}

const val DOWNLOAD_ROOM_BANNER_TAG = "download-room-banner"

private fun clock(epochMs: Long): String =
    DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

const val POLITE_BANNER_TAG = "polite-banner"
private const val REFRESH_MS = 15_000L

@Composable
fun ShellBanners(container: AppContainer, selected: TopLevelDestination) {
    val update by container.appUpdate.status.collectAsStateWithLifecycle()
    val signedIn by container.accountSubscriptions.signedIn.collectAsStateWithLifecycle()
    val all by container.operations.running.collectAsStateWithLifecycle()
    val running = rememberLongRunning(all)
    val homeProblems by container.homeDownloads.problems.collectAsStateWithLifecycle()
    val pausedForRoom by container.autoDownloadsPausedForRoom.collectAsStateWithLifecycle()
    val ways = remember(container) { refusalWaysOf(container) }
    RefusedTapToasts(container.playbackQueue, signedIn, ways)
    QueueNoticeToasts(container.playbackQueue)
    OperationResultToasts(container.operations)
    WhatsNewCardHost(container.whatsNew)
    Column {
        OutOfDateBanner(container.appUpdate, container.appInstaller)
        val first = update !is UpdateStatus.OutOfDate
        OperationsStrip(running, padStatusBar = first, onCancel = container.operations::cancel)
        PoliteBanner(container.polite, signedIn, padStatusBar = first && running.isEmpty())
        val politeIsUp = container.polite.bannerUp()
        DownloadRoomBanner(pausedForRoom, padStatusBar = first && running.isEmpty() && !politeIsUp)
        val aboveIsEmpty = running.isEmpty() && !politeIsUp && pausedForRoom == null
        HomeProblemsBanner(homeProblems, padStatusBar = first && aboveIsEmpty)
        if (!selected.hasItsOwnDevicePicker) {
            PlayOnRow(container.targets, padStatusBar = first && aboveIsEmpty && homeProblems.isEmpty())
        }
    }
}

private fun refusalWaysOf(container: AppContainer): RefusalWays {
    val codecs by lazy { PlatformVideoCodecSupport() }
    return RefusalWays(
        options = { container.targets.options.value },
        heldAtHome = { item -> container.homeDownloads.atHome(item) != null },
        reach = { family -> codecs.reach(family) },
        playOn = { item, option ->
            container.targets.choose(option)
            container.applicationScope.launch { container.playbackQueue.playNow(item) }
        },
        fetchCopy = { item, maxHeight ->
            container.applicationScope.launch {
                Diag.log(
                    "download",
                    "replacing the copy of ${item.item.id.value} this device cannot decode, up to ${maxHeight}p",
                )
                container.downloadManager.delete(item.item.id)
                container.downloadManager.download(item, audioOnly = false, maxHeight = maxHeight)
            }
        },
    )
}
