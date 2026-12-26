package com.dewijones92.totum.tv

import android.text.format.DateUtils
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.modifiers.resizeWithContentScale
import androidx.media3.ui.compose.state.rememberPresentationState
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import com.dewijones92.totum.playback.cast.tv.TvPlayerNow
import kotlinx.coroutines.delay

internal enum class TvNetwork { THERE, NONE, NOT_ALLOWED }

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
    onAllow: () -> Unit,
    onForget: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val ask = ready.ask
        when (face) {
            is TvFace.Waiting -> if (ask == null) Waiting(face, network, ready, onAllow, onForget) else Ask(ask, ready)
            is TvFace.Pairing -> Pairing(face.shown)
            is TvFace.Ready -> if (ask == null) Connected(face.phone) else Ask(ask, ready)
            is TvFace.Playing -> Playing(face, player, touchedAtMs, backAtMs)
        }
    }
}

@Composable
private fun Middle(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 96.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
private fun Big(text: String, style: TextStyle = MaterialTheme.typography.displayMedium) {
    Text(text, color = MaterialTheme.colorScheme.onBackground, style = style, textAlign = TextAlign.Center)
}

@Composable
private fun Line(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    style: TextStyle = MaterialTheme.typography.headlineSmall,
) {
    Text(text, color = color, style = style, textAlign = TextAlign.Center)
}

@Composable
private fun Connected(phone: String) = Middle {
    Big(stringResource(R.string.ready_title, phone))
    Line(stringResource(R.string.ready_how))
}

@Composable
private fun Ask(ask: TvAsk, ready: TvReady) = Middle {
    when (ask) {
        TvAsk.OPEN_THE_PAGE -> {
            Big(stringResource(R.string.ask_title))
            Line(stringResource(R.string.ask_why))
            Button(onClick = ready::openThePage) { Text(stringResource(R.string.ask_open)) }
            Button(onClick = ready::answered) { Text(stringResource(R.string.ask_not_now)) }
        }
        TvAsk.THERE_IS_NO_PAGE -> {
            Big(stringResource(R.string.ask_no_page))
            Line(stringResource(R.string.ask_no_page_how))
            Button(onClick = ready::answered) { Text(stringResource(R.string.ask_understood)) }
        }
    }
}

@Composable
private fun Waiting(
    face: TvFace.Waiting,
    network: TvNetwork,
    ready: TvReady,
    onAllow: () -> Unit,
    onForget: () -> Unit,
) = Middle {
    Big(stringResource(R.string.waiting_title))
    when (network) {
        TvNetwork.THERE -> {
            face.lost?.let { Line(stringResource(R.string.waiting_lost, it), MaterialTheme.colorScheme.tertiary) }
            Line(stringResource(R.string.waiting_name, face.name), MaterialTheme.colorScheme.primary)
            val step = MaterialTheme.typography.titleLarge
            Line(stringResource(R.string.waiting_step_open), style = step)
            Line(stringResource(R.string.waiting_step_cast), style = step)
            Line(stringResource(R.string.waiting_step_choose, face.name), style = step)
        }
        TvNetwork.NONE -> Line(stringResource(R.string.waiting_no_network), MaterialTheme.colorScheme.tertiary)
        TvNetwork.NOT_ALLOWED -> {
            Line(stringResource(R.string.waiting_not_allowed), MaterialTheme.colorScheme.tertiary)
            Button(onClick = onAllow) { Text(stringResource(R.string.waiting_allow)) }
        }
    }
    if (face.phones > 0) {
        Button(onClick = ready::turn) {
            Text(stringResource(if (ready.wanted) R.string.ready_always_on else R.string.ready_always_off))
        }
        Forget(face.phones, onForget)
    }
}

@Composable
private fun Forget(phones: Int, onForget: () -> Unit) {
    var sure by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(sure) {
        delay(TvTimes.WORDS_STAY_MS)
        sure = false
    }
    Button(
        onClick = {
            if (sure) onForget()
            sure = !sure
        },
    ) {
        Text(
            if (sure) {
                stringResource(R.string.waiting_forget_sure)
            } else {
                pluralStringResource(R.plurals.waiting_forget, phones, phones)
            },
        )
    }
}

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

@OptIn(UnstableApi::class)
@Composable
private fun Playing(face: TvFace.Playing, player: Player?, touchedAtMs: Long, backAtMs: Long) {
    val now = face.now
    val size = player?.let { rememberPresentationState(it).videoSizeDp }
    val hasPicture = size != null && now.failure == null
    val moving = now.playing && !now.buffering
    KeepScreenOn(now.playing && now.failure == null)
    var words by remember { mutableStateOf(true) }
    LaunchedEffect(moving, face.title, touchedAtMs) {
        words = true
        delay(TvTimes.WORDS_STAY_MS)
        words = !moving
    }
    var backAgain by remember { mutableStateOf(false) }
    LaunchedEffect(backAtMs) {
        backAgain = backAtMs != 0L
        delay(TvTimes.BACK_AGAIN_MS)
        backAgain = false
    }
    if (now.failure == null && player != null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            PlayerSurface(
                player = player,
                surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                modifier = Modifier.resizeWithContentScale(ContentScale.Fit, size),
            )
        }
    }
    when {
        !hasPicture -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Middle { About(face, backAgain, Alignment.CenterHorizontally, TextAlign.Center) }
        }
        words || backAgain -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = BEHIND_WORDS))
                    .padding(horizontal = 58.dp, vertical = 36.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { About(face, backAgain, Alignment.Start, TextAlign.Start) }
        }
    }
}

@Composable
private fun About(face: TvFace.Playing, backAgain: Boolean, side: Alignment.Horizontal, align: TextAlign) = Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = side,
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        face.title,
        color = MaterialTheme.colorScheme.onBackground,
        style = MaterialTheme.typography.displaySmall,
        textAlign = align,
    )
    face.by?.let { Text(it, color = quiet, style = MaterialTheme.typography.headlineSmall, textAlign = align) }
    val state = if (backAgain) stringResource(R.string.playing_back_again) else stateWords(face.now)
    state?.let {
        Text(
            it,
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = align,
        )
    }
    if (face.now.failure == null) Progress(face.now)
    Text(
        stringResource(R.string.playing_from, face.phone),
        color = quiet,
        style = MaterialTheme.typography.titleLarge,
        textAlign = align,
    )
}

@Composable
private fun Progress(now: TvPlayerNow) {
    val duration = now.durationMs?.takeIf { it > 0 } ?: return
    val style = MaterialTheme.typography.titleLarge
    val color = MaterialTheme.colorScheme.onBackground
    Row(
        modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(clock(now.positionMs), color = color, style = style)
        LinearProgressIndicator(
            progress = { now.positionMs.toFloat() / duration },
            modifier = Modifier.weight(1f),
        )
        Text(clock(duration), color = color, style = style)
    }
}

@Composable
private fun stateWords(now: TvPlayerNow): String? = now.failure?.let { stringResource(wordsFor(it.kind)) } ?: when {
    now.ended -> stringResource(R.string.playing_ended)
    now.buffering -> stringResource(R.string.playing_loading)
    !now.playing -> stringResource(R.string.playing_paused)
    else -> null
}

private fun wordsFor(kind: TvFailure.Kind): Int = when (kind) {
    TvFailure.Kind.PICTURE -> R.string.cannot_picture
    TvFailure.Kind.SOUND -> R.string.cannot_sound
    TvFailure.Kind.NOT_REACHED -> R.string.cannot_reach
    TvFailure.Kind.NOT_FROM_THE_PHONE -> R.string.cannot_other_source
    TvFailure.Kind.NOT_ON_SCREEN -> R.string.cannot_not_on_screen
    TvFailure.Kind.OTHER -> R.string.cannot_other
}

@Composable
private fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}

private fun clock(ms: Long): String = DateUtils.formatElapsedTime(ms.coerceAtLeast(0) / MS_PER_S)

private const val PIN_GROUP = 3
private const val MS_PER_S = 1_000L
private const val BEHIND_WORDS = 0.85f
