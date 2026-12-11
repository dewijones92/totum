package com.dewijones92.totum.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.captions.SecondCaption
import com.dewijones92.totum.data.captions.SecondCaptionPick
import com.dewijones92.totum.data.transcript.Cue
import com.dewijones92.totum.data.transcript.TranscriptResult
import com.dewijones92.totum.data.transcript.textAt
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.ui.common.LocalAppPreferences
import com.dewijones92.totum.ui.common.LocalLivePosition

@Composable
internal fun rememberSecondCaptionLine(state: PlaybackState): State<String?>? {
    val prefs = LocalAppPreferences.current ?: return null
    val loader = LocalTranscripts.current ?: return null
    val settings by prefs.settings.collectAsStateWithLifecycle()
    val wanted = settings.secondCaptionLanguage ?: return null
    val first = state.subtitleLanguage
    val firstIsOffered = first != null && state.subtitleChoices.any { it.sameLanguageAs(first) }
    val cues by produceState(emptyList<Cue>(), state.itemId, state.subtitles, wanted, first, firstIsOffered) {
        value = emptyList()
        val id = state.itemId.value
        when (val pick = SecondCaptionPick.choose(state.subtitles, wanted, first, firstIsOffered)) {
            is SecondCaption.None ->
                Diag.log("subtitles", "dewidebug $id no second caption line [wanted=$wanted first=$first]: ${pick.why}")
            is SecondCaption.Show -> {
                val result = loader.forTrack(id, pick.track)
                Diag.log(
                    "subtitles",
                    "dewidebug $id second caption line in ${pick.track.languageCode} under $first: ${pick.why}; " +
                        "${(result as? TranscriptResult.Loaded)?.cues?.size ?: 0} line(s) loaded " +
                        "[source=${if (pick.track.isSavedOnThisDevice) "saved on this phone" else "the network"} " +
                        "result=${result::class.simpleName}]",
                )
                if (result is TranscriptResult.Loaded) {
                    Vitals.add("captions.secondLineLoaded")
                    value = result.cues
                } else {
                    Vitals.add("captions.secondLineUnavailable")
                }
            }
        }
    }
    val live = LocalLivePosition.current
    return remember(cues, live) { derivedStateOf { cues.textAt(live?.value?.positionMs ?: 0L) } }
}

private fun com.dewijones92.totum.playback.SubtitleChoice.sameLanguageAs(other: String): Boolean =
    languageCode.substringBefore('-').equals(other.substringBefore('-'), ignoreCase = true)
