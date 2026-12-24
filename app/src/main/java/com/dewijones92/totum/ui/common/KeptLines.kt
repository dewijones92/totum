package com.dewijones92.totum.ui.common

import android.content.res.Resources
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.domain.CopyPlace
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.KeptWhere
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PiSays
import com.dewijones92.totum.domain.idOnThePi
import com.dewijones92.totum.domain.keptWhere
import com.dewijones92.totum.domain.opensExternally
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.pins.PinHolding
import com.dewijones92.totum.pins.PinHoldings
import com.dewijones92.totum.ui.player.label
import com.dewijones92.totum.ui.player.rowText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal val LocalPiKnowledge = staticCompositionLocalOf<State<PiKnowledge>> { mutableStateOf(PiKnowledge.NoPi) }

internal val LocalPinHoldings = staticCompositionLocalOf<PinHoldings?> { null }

@Composable
internal fun piSaysOf(id: MediaItemId): PiSays {
    val knowledge = LocalPiKnowledge.current
    val asked = remember(id) { id.idOnThePi }
    val says by remember(knowledge, asked) { derivedStateOf { knowledge.value.about(asked) } }
    return says
}

@Composable
internal fun rememberCopyBytes(id: MediaItemId, download: DownloadState): Long? {
    val path = remember(id, download) {
        (download as? DownloadState.Downloaded)?.localPath
            ?: PhoneMediaIds.parse(id.value)?.let { (_, key) -> PhoneMediaIds.pathOf(key) }
    }
    val bytes by produceState<Long?>(null, path) {
        value = path?.let { withContext(Dispatchers.IO) { File(it).length().takeIf { size -> size > 0 } } }
    }
    return bytes
}

/** One line saying where something is kept. [place] is null when the line names no copy. */
internal data class KeptLine(val text: String, val place: CopyPlace? = null)

internal fun KeptWhere.lines(resources: Resources): List<KeptLine> = when (this) {
    is KeptWhere.Here -> copies.map { KeptLine(it.rowText(), it.place) }
    KeptWhere.OnItsWay, KeptWhere.Asking -> emptyList()
    KeptWhere.NotSaved -> listOf(KeptLine(resources.getString(R.string.kept_not_saved)))
    KeptWhere.NeverSaved -> listOf(KeptLine(resources.getString(R.string.status_online_only)))
    KeptWhere.NotKnown -> listOf(KeptLine(resources.getString(R.string.kept_not_known)))
}

internal fun PinHolding.lines(resources: Resources): List<KeptLine> = when (this) {
    is PinHolding.Whole -> listOfNotNull(
        KeptLine(offlineText(resources, offline), CopyPlace.PHONE),
        onPiLine(resources, onPi),
        KeptLine(
            if (unplayed == 0) {
                resources.getString(R.string.pin_all_played)
            } else {
                resources.getQuantityString(R.plurals.pin_unplayed, unplayed, unplayed)
            },
        ),
    )
    is PinHolding.OnlyHere -> listOfNotNull(
        phone.takeIf { it > 0 }?.let {
            val words = if (songs) R.plurals.pin_songs_here else R.plurals.kept_some_here
            KeptLine(resources.getQuantityString(words, it, it), CopyPlace.PHONE)
        },
        onPiLine(resources, pi),
    ).ifEmpty {
        listOf(KeptLine(resources.getString(if (songs) R.string.kept_no_songs_here else R.string.kept_none_here)))
    }
    PinHolding.Streams -> listOf(KeptLine(resources.getString(R.string.kept_streams)))
    PinHolding.CannotTell -> listOf(KeptLine(resources.getString(R.string.kept_cannot_tell)))
}

private fun onPiLine(resources: Resources, count: Int): KeptLine? = count.takeIf { it > 0 }
    ?.let { KeptLine(resources.getString(R.string.kept_some_on_pi, it), CopyPlace.PI) }

@Composable
internal fun keptWhereOf(item: MediaItem, download: DownloadState): KeptWhere =
    keptWhere(item.id, download, rememberCopyBytes(item.id, download), piSaysOf(item.id), item.opensExternally)

/** Where [item] is kept, said the one way every surface says it. A copy on its way says so in its own line. */
@Composable
internal fun KeptLines(
    item: MediaItem,
    download: DownloadState,
    shownOn: ShownOn,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
) {
    KeptLines(keptWhereOf(item, download), item.id.value, shownOn, modifier, style)
}

@Composable
internal fun KeptLines(
    kept: KeptWhere,
    thing: String,
    shownOn: ShownOn,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
) {
    NoteKept(shownOn, thing, kept.answer())
    KeptText(kept.lines(LocalResources.current), modifier, style)
}

/** How much of the collection behind [pin] is kept, as far as this phone knows without asking anyone. */
@Composable
internal fun HoldingLines(
    pin: Pin,
    shownOn: ShownOn,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
) {
    val holdings = LocalPinHoldings.current ?: return
    val changing = remember(holdings, pin) { holdings.of(pin) }
    val latest by changing.collectAsStateWithLifecycle(null)
    latest?.let { HoldingLines(it, pin.key, shownOn, modifier, style) }
}

@Composable
internal fun HoldingLines(
    holding: PinHolding,
    thing: String,
    shownOn: ShownOn,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
) {
    NoteKept(shownOn, thing, holding.answer())
    KeptText(holding.lines(LocalResources.current), modifier, style)
}

/** For a whole series or folder in Jellyfin: all of it is on the Pi, and how much that is, nobody said. */
@Composable
internal fun OnThePiLine(thing: String, shownOn: ShownOn, style: TextStyle = MaterialTheme.typography.labelSmall) {
    NoteKept(shownOn, thing, KeptAnswer.PI)
    KeptText(listOf(KeptLine(CopyPlace.PI.label(), CopyPlace.PI)), Modifier, style)
}

@Composable
internal fun NoteKept(shownOn: ShownOn, thing: String, answer: KeptAnswer) {
    DisposableEffect(shownOn, thing, answer) {
        KeptTally.shared.note(shownOn, thing, answer)
        onDispose {}
    }
}

@Composable
internal fun KeptText(
    lines: List<KeptLine>,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
) {
    if (lines.isEmpty()) return
    Column(modifier) { lines.forEach { KeptText(it, style) } }
}

@Composable
internal fun KeptText(line: KeptLine, style: TextStyle = MaterialTheme.typography.labelSmall) {
    Text(
        text = line.text,
        style = style,
        color = if (line.place == CopyPlace.PI) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier.testTag(line.place.tag),
    )
}

private val CopyPlace?.tag: String
    get() = when (this) {
        CopyPlace.PHONE -> PHONE_COPY_TAG
        CopyPlace.PI -> PI_COPY_TAG
        null -> NO_COPY_TAG
    }

const val PHONE_COPY_TAG = "copy-phone"
const val PI_COPY_TAG = "copy-pi"
const val NO_COPY_TAG = "copy-none"
