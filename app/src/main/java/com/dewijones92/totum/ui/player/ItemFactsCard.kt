package com.dewijones92.totum.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.labels.voices.VoicesDisplay
import com.dewijones92.totum.data.labels.voices.voicesDisplay
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.keptWhere
import com.dewijones92.totum.domain.opensExternally
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.targets.OtherPlace
import com.dewijones92.totum.ui.common.FACT_SEPARATOR
import com.dewijones92.totum.ui.common.ItemCopyActions
import com.dewijones92.totum.ui.common.LocalAskWhoTalks
import com.dewijones92.totum.ui.common.LocalLivePosition
import com.dewijones92.totum.ui.common.LocalNow
import com.dewijones92.totum.ui.common.LocalOtherPlaces
import com.dewijones92.totum.ui.common.NoteKept
import com.dewijones92.totum.ui.common.ShownOn
import com.dewijones92.totum.ui.common.answer
import com.dewijones92.totum.ui.common.askedAtHomeOf
import com.dewijones92.totum.ui.common.deviceMarkOf
import com.dewijones92.totum.ui.common.downloadFactsOf
import com.dewijones92.totum.ui.common.downloadStateOf
import com.dewijones92.totum.ui.common.fileFacts
import com.dewijones92.totum.ui.common.fromALonger
import com.dewijones92.totum.ui.common.homeJobOf
import com.dewijones92.totum.ui.common.labelsOf
import com.dewijones92.totum.ui.common.lines
import com.dewijones92.totum.ui.common.liveTagFor
import com.dewijones92.totum.ui.common.liveTagLabel
import com.dewijones92.totum.ui.common.nothingHere
import com.dewijones92.totum.ui.common.otherPlaceOf
import com.dewijones92.totum.ui.common.piSaysOf
import com.dewijones92.totum.ui.common.publishedDateAndAge
import com.dewijones92.totum.ui.common.reachedInThePlayer
import com.dewijones92.totum.ui.common.rememberCopyBytes
import com.dewijones92.totum.ui.common.routeText
import com.dewijones92.totum.ui.common.shown
import com.dewijones92.totum.ui.common.styled
import com.dewijones92.totum.ui.common.transferText
import com.dewijones92.totum.ui.common.whoTalks
import com.dewijones92.totum.ui.common.words
import com.dewijones92.totum.video.LiveTag
import kotlinx.coroutines.launch

val LocalPlayingItem = compositionLocalOf<MediaItem?> { null }

@Composable
internal fun ItemFactsCard(
    state: PlaybackState,
    pagePublished: java.time.Instant? = null,
    onSeekTo: ((SeekAsk) -> Unit)? = null,
) {
    val item = LocalPlayingItem.current?.takeIf { it.id == state.itemId }
    val offline = downloadStateOf(state.itemId)
    val home = homeJobOf(state.itemId)
    val device = deviceMarkOf(state.itemId)
    val pi = piSaysOf(state.itemId)
    val bytes = rememberCopyBytes(state.itemId, offline)
    val other = otherPlaceOf(state.itemId)
    val reached = reachedInThePlayer(state)
    val nothingHere = nothingHere(offline)
    val labels = item?.let { labelsOf(it) }
    val asked = item?.let { askedAtHomeOf(it) }
    val waiting = item != null && labels != null && voicesDisplay(
        item = item,
        pillar = state.kind,
        labels = labels,
        asked = asked,
        askWhoTalks = LocalAskWhoTalks.current.value,
    ) == VoicesDisplay.WAITING
    val file = downloadFactsOf(state.itemId)
    val facts = itemFacts(
        item,
        state,
        offline,
        bytes,
        pagePublished,
        pi,
        device,
        other,
        reached,
        nothingHere,
        labels,
        asked,
        file,
        waiting,
    )
    val kept = keptWhere(state.itemId, offline, bytes, pi, opensElsewhere = item?.opensExternally == true)
    NoteKept(ShownOn.ITEM_PAGE, state.itemId.value, kept.answer())
    val liveTag = liveTagFor(state.itemId, item?.contentKind ?: state.contentKind)
    if (facts.isEmpty()) return
    Spacer(Modifier.height(24.dp))
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().testTag(ITEM_FACTS_TAG),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.item_facts_title), style = MaterialTheme.typography.titleMedium)
            facts.forEach { fact ->
                val (label, value) = describe(fact, liveTag)
                val row = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
                Row(row.opens(goingThere(fact, state, onSeekTo)).padding(top = 10.dp)) {
                    Text(
                        text = styledLabel(fact) ?: AnnotatedString(label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(if (value.isEmpty()) WHOLE_WIDTH else LABEL_WEIGHT),
                    )
                    if (value.isNotEmpty()) {
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(VALUE_WEIGHT)
                        )
                    }
                }
            }
            ItemCopyActions(state.itemId, item, offline, home)
        }
    }
}

@Composable
private fun goingThere(fact: ItemFact, state: PlaybackState, onSeekTo: ((SeekAsk) -> Unit)?): (() -> Unit)? {
    val place = (fact as? ItemFact.Elsewhere)?.place?.takeUnless { it.finished }
    val places = LocalOtherPlaces.current
    if (place == null || places == null || onSeekTo == null) return null
    val live = LocalLivePosition.current
    val scope = rememberCoroutineScope()
    return {
        val left = live?.value?.positionMs ?: state.positionMs
        scope.launch { places.leftFor(state.itemId.value, left, state.durationMs) }
        onSeekTo(SeekAsk(SeekSource.OTHER_PLACE, place.positionMs, place.device ?: "this phone"))
    }
}

@Composable
private fun styledLabel(fact: ItemFact): AnnotatedString? =
    (fact as? ItemFact.Copy)?.line?.shown(LocalResources.current)?.copy(facts = "")?.styled()

private fun Modifier.opens(go: (() -> Unit)?): Modifier =
    if (go == null) this else clickable(onClick = go).heightIn(min = 48.dp)

@Composable
private fun whereElse(place: OtherPlace): String {
    val where = place.device ?: stringResource(R.string.other_place_this_phone)
    if (place.finished) return stringResource(R.string.other_place_finished, where)
    return stringResource(R.string.other_place_at, formatTime(place.positionMs), where)
}

@Suppress("CyclomaticComplexMethod")
@Composable
private fun describe(fact: ItemFact, liveTag: LiveTag?): Pair<String, String> = when (fact) {
    is ItemFact.Published -> stringResource(R.string.item_fact_published) to publishedValue(fact)
    is ItemFact.Length -> stringResource(R.string.item_fact_length) to formatTime(fact.ms)
    is ItemFact.Views -> stringResource(R.string.item_fact_views) to fact.text
    is ItemFact.By -> stringResource(R.string.item_fact_by) to fact.name
    is ItemFact.Publisher -> stringResource(R.string.item_fact_publisher) to fact.name
    is ItemFact.Album -> stringResource(R.string.item_fact_album) to fact.title
    is ItemFact.Kind -> stringResource(R.string.item_fact_kind) to kindValue(fact, liveTag)
    ItemFact.MembersOnly -> stringResource(R.string.item_fact_members) to stringResource(R.string.item_fact_yes)
    is ItemFact.WhoTalks ->
        stringResource(R.string.item_fact_who_talks) to whoTalks(fact.told, fact.asked, fact.waiting)
    is ItemFact.FromALonger -> stringResource(R.string.item_fact_clip) to fromALonger(fact.told)
    is ItemFact.Chapters -> stringResource(R.string.item_fact_chapters) to fact.count.toString()
    is ItemFact.Subtitles -> stringResource(R.string.item_fact_subtitles) to fact.languages.joinToString(", ")
    is ItemFact.Skips -> stringResource(R.string.item_fact_skips) to fact.count.toString()
    is ItemFact.Copy -> fact.line.shown(LocalResources.current, saysOffline = true).let { it.words to it.facts }
    is ItemFact.NoCopy -> stringResource(R.string.item_fact_kept) to
        fact.kept.lines(LocalResources.current, nothingHere = false).joinToString("\n") { it.text }
    is ItemFact.Downloading -> stringResource(R.string.item_fact_download) to transferText(fact.transfer)
    is ItemFact.TheFile -> stringResource(R.string.item_fact_file) to LocalResources.current.let {
        fileFacts(it, fact.file) + FACT_SEPARATOR + routeText(it, fact.route)
    }
    is ItemFact.Source -> stringResource(R.string.item_fact_source) to fact.host
    is ItemFact.Device -> stringResource(R.string.item_fact_device) to fact.mark.words()
    is ItemFact.ReachedThere -> stringResource(R.string.item_fact_your_place) to
        stringResource(R.string.your_place_reached, formatTime(fact.positionMs), fact.device)
    is ItemFact.Elsewhere -> stringResource(R.string.item_fact_other_place) to whereElse(fact.place)
}

@Composable
private fun kindValue(fact: ItemFact.Kind, liveTag: LiveTag?): String =
    liveTag?.let { liveTagLabel(it) } ?: stringResource(kindLabel(fact))

@Composable
private fun publishedValue(fact: ItemFact.Published): String {
    val at = fact.at ?: return fact.text.orEmpty()
    return publishedDateAndAge(at, LocalNow.current)
}

private fun kindLabel(fact: ItemFact.Kind): Int = when (fact.kind) {
    MediaContentKind.MUSIC -> R.string.item_kind_song
    MediaContentKind.LIVE -> R.string.item_kind_live
    MediaContentKind.WAS_LIVE -> R.string.item_kind_was_live
    MediaContentKind.SHORT -> R.string.item_kind_short
    MediaContentKind.AUDIOBOOK -> R.string.item_kind_audiobook
    MediaContentKind.STANDARD -> if (fact.isVideo) R.string.item_kind_video else R.string.item_kind_episode
}

internal const val ITEM_FACTS_TAG = "item-facts"
private const val LABEL_WEIGHT = 0.4f
private const val VALUE_WEIGHT = 0.6f
private const val WHOLE_WIDTH = 1f
