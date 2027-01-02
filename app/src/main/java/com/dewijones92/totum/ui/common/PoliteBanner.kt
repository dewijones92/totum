package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.SlowDown
import com.dewijones92.totum.data.update.UpdateStatus
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.saysNoSmallerCopy
import com.dewijones92.totum.downloads.home.fetchSmallerCopy
import com.dewijones92.totum.navigation.TopLevelDestination
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.parts.PartWay
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.polite.Politeness
import com.dewijones92.totum.queue.DownloadRoom
import com.dewijones92.totum.ui.family.WhoControlsThis
import com.dewijones92.totum.ui.library.rememberPartOpener
import com.dewijones92.totum.ui.queue.PlayOnRow
import com.dewijones92.totum.ui.queue.WokenRows
import com.dewijones92.totum.ui.queue.wokenToOffer
import com.dewijones92.totum.video.PlatformVideoCodecSupport
import com.dewijones92.totum.video.reach
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.time.Duration.Companion.minutes

@Composable
fun politeBannerContent(politeness: Politeness, signedIn: Boolean): BannerContent? {
    val slowDown by politeness.gate.slowDown.collectAsStateWithLifecycle()
    val botUntil by politeness.botBackOff.until.collectAsStateWithLifecycle()
    var now by remember(politeness) { mutableLongStateOf(politeness.now()) }
    LaunchedEffect(politeness, slowDown, botUntil) {
        wakeAtEachExpiry(politeness.now, slowDown, botUntil) { now = it }
    }
    val slow = slowDown?.takeIf { it.untilMs > now }
    val bot = botUntil?.takeIf { it > now }
    return when {
        slow != null -> BannerContent(
            politeIdentity(PoliteProblem.SLOW_DOWN, slow.sinceMs),
            stringResource(R.string.polite_slow_down_title),
            listOf(stringResource(R.string.polite_slow_down_detail, clock(slow.untilMs), slow.reason)),
        )
        bot != null && signedIn -> BannerContent(
            politeIdentity(PoliteProblem.BOT_SIGNED_IN, bot),
            stringResource(R.string.polite_bot_title),
            listOf(stringResource(R.string.polite_bot_detail, clock(bot))),
        )
        bot != null -> BannerContent(
            politeIdentity(PoliteProblem.BOT_SIGNED_OUT, bot),
            stringResource(R.string.polite_bot_signed_out_title),
            listOf(stringResource(R.string.polite_bot_signed_out_detail)),
        )
        else -> null
    }
}

private suspend fun wakeAtEachExpiry(
    wallNow: () -> Long,
    slowDown: SlowDown?,
    botUntil: Long?,
    setNow: (Long) -> Unit,
) {
    var at = wallNow()
    setNow(at)
    while (true) {
        val next = listOfNotNull(slowDown?.untilMs, botUntil).filter { it > at }.minOrNull() ?: return
        delay((next - at).coerceAtMost(WALL_CLOCK_CHECK_MS))
        val before = at
        at = wallNow()
        setNow(at)
        slowDown?.takeIf { it.untilMs in (before + 1)..at }?.let {
            logExpiry("YouTube slow-down", it.untilMs, at, it.reason)
        }
        botUntil?.takeIf { it in (before + 1)..at }?.let {
            logExpiry("anonymous YouTube bot back-off", it, at, "a bot check")
        }
    }
}

private fun logExpiry(what: String, until: Long, at: Long, reason: String) {
    Diag.log(
        "banner",
        "dewidebug banner $POLITE_BANNER_TAG: the $what ended: its end time ${Breadcrumbs.formatTime(until)} " +
            "passed (noticed at ${Breadcrumbs.formatTime(at)}, ${at - until} ms after; it was for $reason), " +
            "so its problem ends here and a renewed one shows again",
    )
}

@Composable
fun downloadRoomBannerContent(paused: DownloadRoom?): BannerContent? {
    if (paused == null) return null
    return BannerContent(
        identity = DOWNLOAD_ROOM_PAUSED,
        title = stringResource(R.string.auto_downloads_paused_for_room, paused.freeText, paused.floorText),
        lines = listOf(stringResource(R.string.auto_downloads_paused_for_room_detail)),
    )
}

enum class PoliteProblem(val key: String) {
    SLOW_DOWN("slow-down"),
    BOT_SIGNED_IN("bot-signed-in"),
    BOT_SIGNED_OUT("bot-signed-out"),
}

fun politeIdentity(problem: PoliteProblem, generation: Long): BannerIdentity =
    BannerIdentity(setOf("${problem.key}@$generation"))
val DOWNLOAD_ROOM_PAUSED = BannerIdentity(setOf("paused-for-space"))

const val DOWNLOAD_ROOM_BANNER_TAG = "download-room-banner"

private fun clock(epochMs: Long): String =
    DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

const val POLITE_BANNER_TAG = "polite-banner"
private const val WALL_CLOCK_CHECK_MS = 15_000L

class ShellBannerContents(val polite: BannerContent?, val room: BannerContent?, val home: BannerContent?)

@Composable
fun shellBannerContents(container: AppContainer, signedIn: Boolean): ShellBannerContents {
    val homeProblems by container.homeDownloads.problems.collectAsStateWithLifecycle()
    val pausedForRoom by container.autoDownloadsPausedForRoom.collectAsStateWithLifecycle()
    return ShellBannerContents(
        polite = politeBannerContent(container.polite, signedIn),
        room = downloadRoomBannerContent(pausedForRoom),
        home = homeProblemsBannerContent(homeProblems),
    )
}

@Composable
fun ShellBannerEndsInPictureInPicture(container: AppContainer, banners: BannerVisibility) {
    val signedIn by container.accountSubscriptions.signedIn.collectAsStateWithLifecycle()
    val now = shellBannerContents(container, signedIn)
    val politeEnded = now.polite == null
    LaunchedEffect(banners, politeEnded) {
        if (politeEnded) banners.gone(POLITE_BANNER_TAG, inPictureInPicture = true)
    }
    RecordRoomAndHomeEnds(container, banners, inPictureInPicture = true)
}

/**
 * Collected without the lifecycle on purpose: the banners' content stops being read in the background, so a
 * problem that ended and came back there would look like one that never ended, and stay hidden.
 */
@Composable
private fun RecordRoomAndHomeEnds(container: AppContainer, banners: BannerVisibility, inPictureInPicture: Boolean) {
    LaunchedEffect(container, banners) {
        container.autoDownloadsPausedForRoom.collect { paused ->
            if (paused == null) banners.gone(DOWNLOAD_ROOM_BANNER_TAG, inPictureInPicture)
        }
    }
    LaunchedEffect(container, banners) {
        container.homeDownloads.problems.collect { problems ->
            if (problems.isEmpty()) banners.gone(HOME_PROBLEMS_BANNER_TAG, inPictureInPicture)
        }
    }
}

/**
 * Never lower than the status bar, even with nothing to show. Since Material3 1.5.0 the Scaffold keeps its own
 * distance from the status bar only when its top bar emits nothing at all; an empty Column counts as a top bar of
 * height 0, and the tab was drawn under the clock. Whatever comes first in here pads the status bar inside its own
 * height, so this minimum adds nothing to it.
 */
@Composable
fun ShellBanners(
    container: AppContainer,
    selected: TopLevelDestination,
    banners: BannerVisibility = rememberBannerVisibility(),
) {
    val update by container.appUpdate.status.collectAsStateWithLifecycle()
    val signedIn by container.accountSubscriptions.signedIn.collectAsStateWithLifecycle()
    val all by container.operations.running.collectAsStateWithLifecycle()
    val running = rememberLongRunning(all)
    val contents = shellBannerContents(container, signedIn)
    RecordRoomAndHomeEnds(container, banners, inPictureInPicture = false)
    val ways = remember(container) { refusalWaysOf(container) }
    TellRefusedTaps(container.playbackQueue, signedIn, ways, container.teller)
    TellQueueNotices(container.playbackQueue, container.teller, rememberGoingBack(container))
    TellOperationResults(container.operations, container.teller)
    val openPart = rememberPartOpener(container, PartWay.WHATS_NEW_CARD)
    WhatsNewCardHost(container.whatsNew, container.kidLock) { openPart(TotumPart.WHATS_NEW) }
    CompanionAssetPromptHost(container)
    CheckForAnUpdateAtTheFront(container)
    Column(Modifier.heightIn(min = WindowInsets.statusBars.asPaddingValues().calculateTopPadding())) {
        // The strip below shows the update coming in, with its Cancel: one place says it, never two (ADR 312).
        val updating = running.any { it.kind == OperationKind.UPDATE }
        if (!updating) OutOfDateBanner(container.appUpdate, container.appInstaller)
        val first = updating || update !is UpdateStatus.OutOfDate
        OperationsStrip(running, padStatusBar = first, onCancel = container.operations::cancel)
        val politeContent = contents.polite
        val roomContent = contents.room
        val homeContent = contents.home
        val politeIsUp = banners.holdsTheTop(POLITE_BANNER_TAG, politeContent)
        val roomIsUp = banners.holdsTheTop(DOWNLOAD_ROOM_BANNER_TAG, roomContent)
        val homeIsUp = banners.holdsTheTop(HOME_PROBLEMS_BANNER_TAG, homeContent)
        StatusBanner(politeContent, POLITE_BANNER_TAG, padStatusBar = first && running.isEmpty(), banners = banners)
        StatusBanner(
            roomContent,
            DOWNLOAD_ROOM_BANNER_TAG,
            padStatusBar = first && running.isEmpty() && !politeIsUp,
            banners = banners,
        )
        val aboveIsEmpty = running.isEmpty() && !politeIsUp && !roomIsUp
        StatusBanner(homeContent, HOME_PROBLEMS_BANNER_TAG, padStatusBar = first && aboveIsEmpty, banners = banners)
        DeviceRows(container, selected, atTheTop = first && aboveIsEmpty && !homeIsUp)
    }
}

/** Who controls this device, what was woken from it, and where it plays. */
@Composable
private fun DeviceRows(container: AppContainer, selected: TopLevelDestination, atTheTop: Boolean) {
    val controller by container.family.here.controller.collectAsStateWithLifecycle()
    controller?.let { WhoControlsThis(it, padStatusBar = atTheTop) }
    val woken = wokenToOffer(container.targets)
    val nothingAbove = atTheTop && controller == null
    WokenRows(container.targets, woken, padStatusBar = nothingAbove)
    if (!selected.hasItsOwnDevicePicker) {
        PlayOnRow(container.targets, padStatusBar = nothingAbove && woken.isEmpty())
    }
}

@Composable
private fun CheckForAnUpdateAtTheFront(container: AppContainer) {
    LifecycleStartEffect(container) {
        val watching = container.applicationScope.launch { container.appUpdate.watchAtTheFront(every = 5.minutes) }
        onStopOrDispose { watching.cancel() }
    }
}

private fun refusalWaysOf(container: AppContainer): RefusalWays {
    val codecs by lazy { PlatformVideoCodecSupport() }
    return RefusalWays(
        options = { container.targets.options.value },
        heldAtHome = { item -> container.homeDownloads.atHome(item) != null },
        reach = { codec -> codecs.reach(codec) },
        playOn = { item, option ->
            container.targets.chooseToPlay(option)
            container.applicationScope.launch { container.playbackQueue.playNow(item) }
        },
        fetchCopy = { item, maxHeight ->
            container.applicationScope.launch { container.downloadManager.fetchSmallerCopy(item, maxHeight) }
        },
        saidNoSmaller = { id ->
            container.downloadManager.failedUpgrades.value[id]?.failure?.saysNoSmallerCopy == true
        },
    )
}
