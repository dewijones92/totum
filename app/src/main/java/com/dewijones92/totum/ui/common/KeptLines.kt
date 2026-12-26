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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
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

/** Whether the app knows that this device has no copy and none is on its way: only then is one "only on the Pi". */
@Composable
internal fun nothingHere(download: DownloadState): Boolean =
    LocalDownloadsRead.current.value && download !is DownloadState.Downloading

/** How much a line stands out: the copy in your hand most, one that is only somewhere else less, the rest not. */
internal enum class KeptLook { HERE, ELSEWHERE, QUIET }

/** One line saying where something is kept, [words] first. [place] is null when the line names no copy. */
internal data class KeptLine(
    val words: String,
    val place: CopyPlace? = null,
    val look: KeptLook = KeptLook.QUIET,
    val facts: String = "",
) {
    val text: String get() = listOf(words, facts).filter { it.isNotEmpty() }.joinToString(FACT_SEPARATOR)
}

internal fun CopyLine.shown(resources: Resources, saysOffline: Boolean = false): KeptLine {
    val offline = resources.getString(R.string.kept_plays_offline).takeIf { saysOffline && playsOffline }
    return KeptLine(
        words = resources.getString(says.words),
        place = if (says == CopySays.HERE) CopyPlace.PHONE else CopyPlace.PI,
        look = when (says) {
            CopySays.HERE -> KeptLook.HERE
            CopySays.ALSO_ON_PI -> KeptLook.QUIET
            CopySays.ONLY_ON_PI, CopySays.ON_PI -> KeptLook.ELSEWHERE
        },
        facts = listOfNotNull(facts.takeIf { it.isNotEmpty() }, offline).joinToString(FACT_SEPARATOR),
    )
}

internal fun KeptWhere.lines(
    resources: Resources,
    nothingHere: Boolean,
    saysOffline: Boolean = false,
): List<KeptLine> = when (this) {
    is KeptWhere.Here -> copyLines(nothingHere).map { it.shown(resources, saysOffline) }
    KeptWhere.OnItsWay, KeptWhere.Asking -> emptyList()
    KeptWhere.NotSaved -> listOf(KeptLine(resources.getString(R.string.kept_not_saved)))
    KeptWhere.NeverSaved -> listOf(KeptLine(resources.getString(R.string.status_online_only)))
    KeptWhere.NotKnown -> listOf(KeptLine(resources.getString(R.string.kept_not_known)))
}

internal fun PinHolding.lines(resources: Resources): List<KeptLine> = when (this) {
    is PinHolding.Whole -> listOfNotNull(
        offlineLine(resources, offline),
        onPiLine(resources, onPi, someHere = offline.downloaded > 0),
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
            KeptLine(resources.getQuantityString(words, it, it), CopyPlace.PHONE, KeptLook.HERE)
        },
        onPiLine(resources, pi, someHere = phone > 0),
    ).ifEmpty {
        listOf(KeptLine(resources.getString(if (songs) R.string.kept_no_songs_here else R.string.kept_none_here)))
    }
    PinHolding.Streams -> listOf(KeptLine(resources.getString(R.string.status_online_only)))
    PinHolding.CannotTell -> listOf(KeptLine(resources.getString(R.string.kept_cannot_tell)))
}

private fun onPiLine(resources: Resources, count: Int, someHere: Boolean): KeptLine? = count.takeIf { it > 0 }?.let {
    val look = if (someHere) KeptLook.QUIET else KeptLook.ELSEWHERE
    KeptLine(resources.getString(R.string.kept_some_on_pi, it), CopyPlace.PI, look)
}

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
    saysOffline: Boolean = false,
) {
    val kept = keptWhereOf(item, download)
    KeptLines(kept, item.id.value, shownOn, nothingHere(download), modifier, style, saysOffline)
}

@Composable
internal fun KeptLines(
    kept: KeptWhere,
    thing: String,
    shownOn: ShownOn,
    nothingHere: Boolean,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
    saysOffline: Boolean = false,
) {
    NoteKept(shownOn, thing, kept.answer())
    KeptText(kept.lines(LocalResources.current, nothingHere, saysOffline), modifier, style)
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

/** For a whole series or folder in Jellyfin: all of it is on the Pi, and how much of it is here too, nobody said. */
@Composable
internal fun OnThePiLine(thing: String, shownOn: ShownOn, style: TextStyle = MaterialTheme.typography.labelSmall) {
    NoteKept(shownOn, thing, KeptAnswer.PI)
    KeptText(CopyLine(CopySays.ON_PI).shown(LocalResources.current), style)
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
        text = line.styled(),
        style = style,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag(line.place.tag),
    )
}

/** The words for the place are bold as well as coloured, because colour is never the only sign. */
@Composable
internal fun KeptLine.styled(): AnnotatedString {
    val colour = when (look) {
        KeptLook.HERE -> MaterialTheme.colorScheme.primary
        KeptLook.ELSEWHERE -> MaterialTheme.colorScheme.onSurface
        KeptLook.QUIET -> return AnnotatedString(text)
    }
    return buildAnnotatedString {
        withStyle(SpanStyle(color = colour, fontWeight = FontWeight.Bold)) { append(words) }
        append(text.removePrefix(words))
    }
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
