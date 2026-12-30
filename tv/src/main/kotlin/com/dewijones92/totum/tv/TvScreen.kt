package com.dewijones92.totum.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.dewijones92.totum.playback.cast.tv.TvAtHome
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFrom
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import com.dewijones92.totum.playback.cast.tv.dlna.Sender

internal enum class TvNetwork { THERE, NONE, NOT_HEARD, NOT_ALLOWED }

internal object TvTimes {
    const val BACK_AGAIN_MS = 3_000L
    const val WORDS_STAY_MS = 5_000L
}

@Composable
internal fun TvScreen(
    face: TvFace,
    player: Player?,
    network: TvNetwork,
    touchedAtMs: Long,
    backAtMs: Long,
    ready: TvReady,
    others: TvOthers,
    onAllow: () -> Unit,
    onForgetEverything: () -> Unit,
    onForgetPhone: (id: String) -> Unit,
    onForget: (Sender) -> Unit,
    onAnswer: (Sender, Boolean) -> Unit,
) {
    var settings by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val ask = ready.ask
        when (face) {
            is TvFace.Waiting -> when {
                ask != null -> Ask(ask, ready)
                settings -> Settings(face.phones, ready, others, onForgetEverything, onForgetPhone, onForget) {
                    settings = false
                }
                else -> Waiting(face, network, others.wanted, onAllow) { settings = true }
            }
            is TvFace.Asking -> Asking(face.sender, onAnswer)
            is TvFace.Pairing -> Pairing(face.shown)
            is TvFace.Ready -> if (ask == null) {
                Middle {
                    Big(stringResource(R.string.ready_title, face.phone))
                    val another = face.from == TvFrom.ANOTHER_APP
                    Line(stringResource(if (another) R.string.ready_how_there else R.string.ready_how))
                }
            } else {
                Ask(ask, ready)
            }
            is TvFace.Playing -> Playing(face, player, touchedAtMs, backAtMs)
        }
    }
}

@Composable
internal fun Middle(gap: Dp = 16.dp, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 96.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
internal fun Big(text: String, style: TextStyle = MaterialTheme.typography.displayMedium) {
    Text(text, color = MaterialTheme.colorScheme.onBackground, style = style, textAlign = TextAlign.Center)
}

@Composable
internal fun Line(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    style: TextStyle = MaterialTheme.typography.headlineSmall,
) {
    Text(text, color = color, style = style, textAlign = TextAlign.Center)
}

@Composable
private fun Waiting(
    face: TvFace.Waiting,
    network: TvNetwork,
    othersMaySend: Boolean,
    onAllow: () -> Unit,
    onSettings: () -> Unit,
) = Middle(gap = 12.dp) {
    Big(stringResource(R.string.waiting_title))
    when (network) {
        TvNetwork.THERE -> {
            Line(stringResource(R.string.waiting_name, face.name), MaterialTheme.colorScheme.primary)
            when (val lost = face.lost) {
                null -> Steps()
                else -> Line(stringResource(R.string.waiting_lost, lost), MaterialTheme.colorScheme.tertiary)
            }
            face.home.words()?.let { Line(stringResource(it), style = MaterialTheme.typography.titleLarge) }
            if (othersMaySend) {
                Line(stringResource(R.string.waiting_others), style = MaterialTheme.typography.titleLarge)
            }
        }
        TvNetwork.NOT_HEARD -> Line(stringResource(R.string.waiting_not_heard), MaterialTheme.colorScheme.tertiary)
        TvNetwork.NONE -> Line(stringResource(R.string.waiting_no_network), MaterialTheme.colorScheme.tertiary)
        TvNetwork.NOT_ALLOWED -> {
            Line(stringResource(R.string.waiting_not_allowed), MaterialTheme.colorScheme.tertiary)
            TvButton(stringResource(R.string.waiting_allow), first = true, onClick = onAllow)
        }
    }
    TvButton(stringResource(R.string.settings_open), first = network != TvNetwork.NOT_ALLOWED, onClick = onSettings)
}

private fun TvAtHome.words(): Int? = when (this) {
    TvAtHome.NOT_LET_IN -> null
    TvAtHome.IN_TOUCH -> R.string.waiting_home
    TvAtHome.OUT_OF_TOUCH -> R.string.waiting_home_silent
    TvAtHome.NO_LONGER_LET_IN -> R.string.waiting_home_over
}

@Composable
private fun Steps() = listOf(R.string.waiting_step_open, R.string.waiting_step_cast, R.string.waiting_step_choose)
    .forEach { Line(stringResource(it), style = MaterialTheme.typography.titleLarge) }

@Composable
private fun Pairing(shown: TvPairingShown) = Middle {
    when (shown) {
        is TvPairingShown.Pin -> {
            Big(stringResource(R.string.pairing_title, shown.phone))
            Line(stringResource(R.string.pairing_how))
            Text(
                shown.pin.chunked(PIN_GROUP).joinToString(" "),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.displayLarge.copy(fontSize = 96.sp, lineHeight = 104.sp),
            )
            Line(stringResource(R.string.pairing_not_you))
        }
        is TvPairingShown.Paired -> Big(stringResource(R.string.pairing_done, shown.phone))
        is TvPairingShown.TooManyTries ->
            Big(pluralStringResource(R.plurals.pairing_too_many, shown.waitS, shown.phone, shown.waitS))
    }
}

private const val PIN_GROUP = 3
