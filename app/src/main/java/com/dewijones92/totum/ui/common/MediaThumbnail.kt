package com.dewijones92.totum.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.youTubeThumbnailFallback
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.pictures.isGoneForGood
import com.dewijones92.totum.pictures.rememberPictureAttempt

/**
 * The one thumbnail/artwork image in the app — used identically for podcast
 * episodes, videos, channels and search hits. Give it whatever [url] the item
 * carries ([com.dewijones92.totum.domain.MediaItem.thumbnailUrl],
 * `SearchHit.artworkUrl`, `PlaybackState.artworkUrl`); a missing or
 * still-loading image shows a neutral placeholder glyph, so a null [url] is a
 * perfectly valid, tidy state rather than a blank hole.
 *
 * The image crops to fill its box ([ContentScale.Crop]) so mixed aspect ratios
 * (square podcast art, 16:9 video stills) sit uniformly in a list.
 *
 * [durationLabel] rides in the bottom-right corner, where every video app puts it and
 * where nothing can push it out: as part of the subtitle line it was the first thing an
 * ellipsis ate, so the one number you scan a list for was the one most often missing.
 */
@Composable
fun MediaThumbnail(
    url: HttpUrl?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    // 12dp rather than 8: at the larger artwork size 8dp reads as an almost-square with the corners
    // knocked off, where 12 reads as deliberate. Matches the cards and sheets elsewhere.
    shape: Shape = RoundedCornerShape(12.dp),
    durationLabel: String? = null,
    blurred: Boolean = false,
    lengthChip: LengthChipStyle = LengthChipStyle.Regular,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        // Sits behind the image, so it shows through while loading and stays
        // visible if the url is null or the fetch fails.
        Icon(
            imageVector = Icons.Outlined.Image,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxSize(PLACEHOLDER_GLYPH_FRACTION),
        )
        if (url != null) {
            var portrait by remember(url) { mutableStateOf(false) }
            var activeUrl by remember(url) { mutableStateOf(url) }
            val attempt = rememberPictureAttempt(activeUrl)
            key(activeUrl, attempt.number) {
                AsyncImage(
                    model = activeUrl.value,
                    contentDescription = contentDescription,
                    contentScale = thumbnailScale(portrait),
                    onSuccess = { loaded ->
                        attempt.loaded()
                        portrait = isPortrait(loaded.result.image.width, loaded.result.image.height)
                    },
                    onError = { error ->
                        val fallback = if (isGoneForGood(error.result.throwable)) {
                            activeUrl.youTubeThumbnailFallback()
                        } else {
                            null
                        }
                        if (fallback != null) {
                            Diag.log("pictures", "dewidebug thumbnail 404/410 fallback -> hqdefault")
                            activeUrl = fallback
                        } else {
                            attempt.failed(error.result.throwable)
                        }
                    },
                    modifier = if (blurred) Modifier.fillMaxSize().blur(SPOILER_BLUR) else Modifier.fillMaxSize(),
                )
            }
        }
        durationLabel?.let { DurationChip(it, lengthChip, Modifier.align(lengthChip.corner)) }
    }
}

enum class LengthChipStyle(internal val compact: Boolean, internal val corner: Alignment) {
    Regular(compact = false, corner = Alignment.BottomEnd),
    Compact(compact = true, corner = Alignment.BottomEnd),
    CompactAtTopStart(compact = true, corner = Alignment.TopStart),
}

internal fun isPortrait(width: Int, height: Int): Boolean = width > 0 && height > width * PORTRAIT_RATIO

internal fun thumbnailScale(portrait: Boolean): ContentScale = if (portrait) ContentScale.Fit else ContentScale.Crop

private const val PORTRAIT_RATIO = 1.1f

/** Black-on-white-ish so it stays readable over any still, as YouTube's own does. */
@Composable
private fun DurationChip(label: String, style: LengthChipStyle, modifier: Modifier = Modifier) {
    val compact = style.compact
    val smallest = with(LocalDensity.current) { SMALLEST_CHIP_TEXT.toSp() }
    Text(
        text = label,
        autoSize = if (compact) TextAutoSize.StepBased(smallest, COMPACT_CHIP_TEXT, CHIP_TEXT_STEP) else null,
        softWrap = false,
        style = if (compact) {
            MaterialTheme.typography.labelSmall.copy(fontSize = COMPACT_CHIP_TEXT, lineHeight = COMPACT_CHIP_LINE)
        } else {
            MaterialTheme.typography.labelSmall
        },
        color = Color.White,
        maxLines = 1,
        modifier = modifier
            .padding(if (compact) 2.dp else 3.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Color.Black.copy(alpha = CHIP_SCRIM))
            .padding(horizontal = if (compact) 3.dp else 4.dp, vertical = if (compact) 0.dp else 1.dp),
    )
}

private val COMPACT_CHIP_TEXT = 9.sp
private val COMPACT_CHIP_LINE = 1.2.em
private val SMALLEST_CHIP_TEXT = 6.dp
private val CHIP_TEXT_STEP = 0.25.sp

private val SPOILER_BLUR = 28.dp
private const val PLACEHOLDER_GLYPH_FRACTION = 0.4f
private const val CHIP_SCRIM = 0.72f

@Composable
fun SourceArtwork(url: HttpUrl?, pillar: MediaKind, modifier: Modifier = Modifier) {
    MediaThumbnail(
        url = url,
        contentDescription = null,
        modifier = modifier,
        shape = sourceArtworkShape(pillar),
    )
}

internal fun sourceArtworkShape(pillar: MediaKind): Shape = when (pillar) {
    MediaKind.VIDEO -> CircleShape
    MediaKind.PODCAST -> RoundedCornerShape(8.dp)
}
