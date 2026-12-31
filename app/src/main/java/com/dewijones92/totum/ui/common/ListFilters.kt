package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedFilter
import com.dewijones92.totum.domain.ItemFilters
import com.dewijones92.totum.domain.KindFilter
import com.dewijones92.totum.domain.LengthFilter
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PublishedWithin
import com.dewijones92.totum.domain.VoicesFilter
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.domain.playsWithNoSignal
import com.dewijones92.totum.video.LiveTag
import com.dewijones92.totum.video.liveTagOf
import com.dewijones92.totum.video.videoIdOf

private val ItemFiltersSaver = Saver<MutableState<ItemFilters>, List<String>>(
    save = {
        with(it.value) {
            listOf(downloaded.name, length.name, kind.name, within.name, voices.name, "$hideClips")
        }
    },
    restore = { saved ->
        mutableStateOf(
            ItemFilters(
                DownloadedFilter.valueOf(saved[0]),
                LengthFilter.valueOf(saved[1]),
                KindFilter.valueOf(saved[2]),
                PublishedWithin.valueOf(saved[3]),
                voices = parseVoicesFilter(saved.getOrNull(4)),
                hideClips = saved.getOrNull(5).toBoolean(),
            ),
        )
    },
)

private fun parseVoicesFilter(saved: String?): VoicesFilter = when (saved) {
    "true" -> VoicesFilter.CONVERSATIONS
    "false", null -> VoicesFilter.ANY
    else -> VoicesFilter.entries.find { it.name == saved } ?: VoicesFilter.ANY
}

@Composable
fun rememberItemFilters(place: String): MutableState<ItemFilters> =
    rememberSaveable(place, saver = ItemFiltersSaver) { mutableStateOf(ItemFilters()) }

@Composable
fun <T> List<T>.filteredByItems(
    filters: ItemFilters,
    playable: ((T) -> PlayableItem)? = null,
    item: (T) -> MediaItem,
): List<T> {
    val downloads = LocalDownloadStates.current
    val liveStates = LocalLiveStates.current
    val now = LocalNow.current
    val labels = LocalItemLabels.current
    return remember(this, filters, downloads, liveStates, now, labels) {
        derivedStateOf {
            if (!filters.isActive) {
                this
            } else {
                filter { entry ->
                    val media = item(entry)
                    val liveNow = liveTagOf(media.contentKind, videoIdOf(media.id)?.let { liveStates.value[it] }) ==
                        LiveTag.Live
                    val state = downloads.value[media.id] ?: DownloadState.NotDownloaded
                    val playsOffline = (playable?.invoke(entry) ?: media.asPlayable()).playsWithNoSignal(state)
                    val onDisk = state is DownloadState.Downloaded
                    filters.accepts(media, onDisk, now, liveNow, playsOffline, labels.value.of(media))
                }
            }
        }
    }.value
}

class ListShape(val sort: MutableState<MediaSort>, val filters: MutableState<ItemFilters>)

@Composable
fun rememberListShape(place: String): ListShape {
    val sort = rememberSaveable(place) { mutableStateOf(MediaSort.AS_LISTED) }
    return ListShape(sort, rememberItemFilters(place))
}

@Composable
fun <T> List<T>.shapedBy(shape: ListShape, item: (T) -> MediaItem): List<T> {
    val filtered = filteredByItems(shape.filters.value, item = item)
    val order = shape.sort.value
    return remember(filtered, order) { order.sortedBy(filtered, item = item) }
}

@Composable
fun ShapeControl(shape: ListShape, addedKnown: Boolean = false, sorts: List<MediaSort>? = null) {
    SortControl(
        options = sorts ?: MediaSort.offered(addedKnown),
        current = shape.sort.value,
        label = { it.labelRes },
        onSelect = { shape.sort.value = it },
        filters = shape.filters.value,
        onFilters = { shape.filters.value = it },
    )
}
