package com.dewijones92.totum.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.dewijones92.totum.R
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.TransferPlace
import com.dewijones92.totum.ui.common.DownloadFactsSheet
import com.dewijones92.totum.ui.common.HomeRow
import com.dewijones92.totum.ui.common.ToldDownload
import com.dewijones92.totum.ui.common.downloadFactsOf
import com.dewijones92.totum.ui.common.told
import com.dewijones92.totum.ui.common.toldPillar
import kotlinx.coroutines.delay

/** Which download has its details open. The page keeps it, as a row that goes to another section is a new row there. */
@Stable
internal class OpenedDetails(id: String? = null, onPi: Boolean = false) {
    var id: String? by mutableStateOf(id)
        private set
    var onPi: Boolean by mutableStateOf(onPi)
        private set

    val open: (MediaItemId, ToldDownload) -> Unit = { item, told ->
        this.onPi = told.place == TransferPlace.PI
        this.id = item.value
    }

    fun close() {
        id = null
    }

    companion object {
        val Saver = listSaver<OpenedDetails, String>(
            save = { opened -> listOf(opened.id.orEmpty(), opened.onPi.toString()) },
            restore = { (id, onPi) -> OpenedDetails(id.ifEmpty { null }, onPi.toBoolean()) },
        )
    }
}

@Composable
internal fun rememberOpenedDetails(): OpenedDetails = rememberSaveable(saver = OpenedDetails.Saver) { OpenedDetails() }

/** All that the page knows of its downloads, to find one of them in whatever section it is. */
internal class EveryDownload(
    val running: RunningDownloads,
    val stopped: List<LibraryViewModel.Failed>,
    val finished: List<LibraryViewModel.Entry>,
    val home: HomeSection,
    val onRetry: (MediaItemId) -> Unit = {},
)

internal class Details(val item: MediaItem, val told: ToldDownload, val onFetchAnyway: (() -> Unit)? = null)

/** An item can be on the phone and on the Pi. The one whose row was tapped comes first. */
internal fun EveryDownload.detailsOf(id: MediaItemId, onPi: Boolean, facts: DownloadFacts?): Details? {
    val job = home.live.firstOrNull { it.id == id.value }
    val onPhone = onPhone(id, facts, fromPi = job?.state == HomeJobState.DONE)
    val atHome = job?.let(::atHome)
    return if (onPi) atHome ?: onPhone else onPhone ?: atHome
}

private fun EveryDownload.onPhone(id: MediaItemId, facts: DownloadFacts?, fromPi: Boolean): Details? =
    running.active.firstOrNull { it.id == id && it is ActiveDownload.OnPhone }
        ?.let { Details(it.item, it.told(facts, fromPi)) }
        ?: running.retrying.firstOrNull { it.id == id && !it.atHome }
            ?.let { Details(it.item, it.told(facts, onPi = null)) }
        ?: stopped.firstOrNull { it.id == id }
            ?.let { one -> Details(one.item, one.told(facts), { onRetry(id) }.takeIf { one.fetchesAnyway }) }
        ?: finished.firstOrNull { it.item.id == id }
            ?.let { one -> one.media.state.told(one.item.toldPillar, facts)?.let { Details(one.item, it) } }

private fun EveryDownload.atHome(job: HomeJob): Details {
    val item = job.mediaItem()
    val isAFilm = HomeRow.offers(job, DownloadState.NotDownloaded).retryWords == R.string.downloads_fetch_anyway
    return Details(item, job.told(item.toldPillar), { home.onRetry(item.id) }.takeIf { isAFilm })
}

/** Between two sections a download can be in no list for a moment. One that stays away is gone, with its details. */
@Composable
internal fun OpenedDetailsSheet(opened: OpenedDetails, every: EveryDownload) {
    val id = opened.id?.let(::MediaItemId) ?: return
    val now = every.detailsOf(id, opened.onPi, downloadFactsOf(id))
    val last = remember(id) { LastTold() }
    if (now != null) last.details = now
    LaunchedEffect(id, now == null) {
        if (now != null) return@LaunchedEffect
        delay(GONE_AFTER_MS)
        opened.close()
    }
    last.details?.let { DownloadFactsSheet(it.item, it.told, it.onFetchAnyway, opened::close) }
}

private class LastTold(var details: Details? = null)

private const val GONE_AFTER_MS = 1_000L
