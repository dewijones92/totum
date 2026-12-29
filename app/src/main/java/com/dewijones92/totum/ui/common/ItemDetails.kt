package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.pillar
import com.dewijones92.totum.domain.withLength
import com.dewijones92.totum.video.LiveTag
import java.time.Instant
import java.time.ZoneId

fun itemDetails(
    item: MediaItem,
    zone: ZoneId = ZoneId.systemDefault(),
    now: Instant = Instant.now(),
    liveTag: LiveTag? = null,
): List<String> {
    val music = item.contentKind == MediaContentKind.MUSIC
    return listOfNotNull(
        item.author?.let { "${if (music) FactEmoji.ARTIST else FactEmoji.CHANNEL} $it" },
        item.publisher?.let { "${FactEmoji.PUBLISHER} $it" },
        item.album?.title?.let { "${FactEmoji.ALBUM} $it" },
        publishedLine(item, now, zone),
        iPlayerAvailability(item, now, zone),
        item.duration?.let { "⏱️ ${formatLength(it.inWholeSeconds)}" },
        item.viewsText?.let { "${FactEmoji.VIEWS} $it" },
        "🎞️ ${liveTag?.let(::liveKindName) ?: kindName(item.contentKind)}" +
            if (item.membersOnly) " · 💎 members only" else "",
        item.chapters.takeIf { it.isNotEmpty() }?.let { "📑 ${it.size} chapters" },
        (item.mediaUrl ?: item.sourceUrl)?.let { "$LINK_PREFIX${it.value}" },
        "$ID_PREFIX${item.id.value}",
        item.description?.trim()?.takeIf { it.isNotEmpty() }?.let { "📝 $it" },
    )
}

private fun publishedLine(item: MediaItem, now: Instant, zone: ZoneId): String? =
    (item.publishedAt?.let { publishedDateAndAge(it, now, zone) } ?: item.publishedText)
        ?.let { "${FactEmoji.PUBLISHED} $it" }

private fun kindName(kind: MediaContentKind) = when (kind) {
    MediaContentKind.STANDARD -> "Video or episode"
    MediaContentKind.LIVE -> "Live"
    MediaContentKind.WAS_LIVE -> "Was live"
    MediaContentKind.SHORT -> "Short"
    MediaContentKind.MUSIC -> "Song"
    MediaContentKind.AUDIOBOOK -> "Book chapter"
}

private fun liveKindName(tag: LiveTag) = when (tag) {
    LiveTag.Live -> "Live"
    LiveTag.WasLive -> "Was live"
    is LiveTag.StartsSoon -> "Live, starts soon"
}

private fun formatLength(seconds: Long): String {
    val h = seconds / SECONDS_PER_HOUR
    val m = seconds % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
    val s = seconds % SECONDS_PER_MINUTE
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
internal fun DetailsSection(item: MediaItem) {
    var open by remember(item.id) { mutableStateOf(false) }
    SheetRow(
        Icons.Outlined.Info,
        stringResource(if (open) R.string.details_hide else R.string.details_show),
        DETAILS_TAG,
    ) {
        open = !open
        if (open) Diag.log("details", "details opened for ${item.id.value}")
    }
    MomentsList(item, Modifier.padding(horizontal = 24.dp))
    if (open) {
        Column(Modifier.padding(horizontal = 24.dp).testTag(DETAILS_LIST_TAG)) {
            val linkColor = MaterialTheme.colorScheme.primary
            val openLink = rememberLinkOpener()
            val hidingSpoilers = item.face().shielded
            val known = shownLength(item)
            val facts = if (hidingSpoilers) item.copy(duration = null, description = null) else item.withLength(known)
            itemDetails(facts, liveTag = liveTagFor(item.id, item.contentKind)).forEach { line ->
                val style = MaterialTheme.typography.bodyMedium
                val shown = line.withLinks(linkColor, openLink)
                when {
                    line.startsWith(ID_PREFIX) -> CopyableText(
                        line.removePrefix(ID_PREFIX),
                        stringResource(R.string.details_copy_id),
                        style,
                        shown = shown,
                    )
                    line.startsWith(LINK_PREFIX) -> CopyableText(
                        line.removePrefix(LINK_PREFIX),
                        stringResource(R.string.details_copy_link),
                        style,
                        shown = shown,
                    )
                    else -> Text(shown, style = style, modifier = Modifier.padding(vertical = 4.dp))
                }
            }
            KeptLines(
                item,
                downloadStateOf(item.id),
                ShownOn.ITEM_MENU,
                Modifier.padding(vertical = 4.dp),
                MaterialTheme.typography.bodyMedium,
                saysOffline = true,
            )
            DownloadDetailsOf(item)
        }
    }
}

/** What is known of the download, on the phone or else on the Pi; nothing where there is none. */
@Composable
private fun DownloadDetailsOf(item: MediaItem) {
    val onPhone = downloadStateOf(item.id).told(item.pillar, downloadFactsOf(item.id))
    val told = onPhone ?: homeJobOf(item.id)?.told(item.pillar) ?: return
    DownloadFactLines(told, Modifier.padding(vertical = 4.dp))
}

private const val LINK_PREFIX = "🔗 "
private const val ID_PREFIX = "🆔 "
const val DETAILS_TAG = "item-details"
const val DETAILS_LIST_TAG = "item-details-list"
private const val SECONDS_PER_HOUR = 3_600
private const val SECONDS_PER_MINUTE = 60
