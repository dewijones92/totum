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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.modifiers.resizeWithContentScale
import androidx.media3.ui.compose.state.rememberPresentationState
import com.dewijones92.totum.domain.CodecWords
import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvFrom
import com.dewijones92.totum.playback.cast.tv.TvPlayerNow
import com.dewijones92.totum.playback.cast.tv.TvTeller
import com.dewijones92.totum.playback.cast.tv.words
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
internal fun Playing(face: TvFace.Playing, player: Player?, touchedAtMs: Long, backAtMs: Long) {
    val now = face.now
    val size = player?.let { rememberPresentationState(it).videoSizeDp }
    val hasPicture = size != null && now.failure == null
    val moving = now.playing && !now.buffering
    KeepScreenOn(now.playing && now.failure == null)
    var words by remember { mutableStateOf(true) }
    LaunchedEffect(moving, face.title, touchedAtMs, now.cannot) {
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
            Middle { About(face, backAgain, false, Alignment.CenterHorizontally, TextAlign.Center) }
        }
        words || backAgain -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = BEHIND_WORDS))
                    .padding(horizontal = 58.dp, vertical = 36.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { About(face, backAgain, true, Alignment.Start, TextAlign.Start) }
        }
    }
}

@Composable
private fun About(
    face: TvFace.Playing,
    backAgain: Boolean,
    hasPicture: Boolean,
    side: Alignment.Horizontal,
    align: TextAlign,
) = Column(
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
    val state = if (backAgain) stringResource(R.string.playing_back_again) else stateWords(face.now, face.teller)
    state?.let {
        Text(
            it,
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = align,
        )
    }
    face.now.failure?.let { Why(it, face.teller, align) } ?: run {
        face.now.cannot.mapNotNull { missingWords(it, hasPicture) }.forEach {
            Text(it, color = quiet, style = MaterialTheme.typography.titleLarge, textAlign = align)
        }
        Progress(face.now)
    }
    Text(
        when (face.from) {
            TvFrom.PHONE -> stringResource(R.string.playing_from, face.phone)
            TvFrom.HOME -> stringResource(R.string.playing_from_home)
            TvFrom.ANOTHER_APP -> stringResource(R.string.playing_from_another, face.phone)
        },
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
private fun stateWords(now: TvPlayerNow, teller: TvTeller): String? = when {
    now.failure != null -> now.failure?.words(teller)?.let { "⚠️ ${it.what.asASentence()}" }
    now.ended -> stringResource(R.string.playing_ended)
    now.buffering -> stringResource(R.string.playing_loading)
    !now.playing -> stringResource(R.string.playing_paused)
    else -> null
}

@Composable
private fun missingWords(lost: CannotPlay, hasPicture: Boolean): String? {
    val what = CodecWords.of(lost.kind, lost.codecs)
    return when (lost.part) {
        CannotPlay.Part.SOUND -> stringResource(R.string.playing_no_sound, what)
        CannotPlay.Part.PICTURE -> when {
            lost.why == CannotPlay.Why.TOO_SLOW -> stringResource(R.string.playing_too_slow, what)
            hasPicture -> null
            else -> stringResource(R.string.playing_no_picture, what)
        }
        CannotPlay.Part.FILE -> null
    }
}

@Composable
private fun Why(failure: TvFailure, teller: TvTeller, align: TextAlign) {
    val words = failure.words(teller)
    val style = MaterialTheme.typography.titleLarge
    val why = "${words.why.asASentence()}."
    Text(why, color = MaterialTheme.colorScheme.onBackground, style = style, textAlign = align)
    Text(words.helps, color = MaterialTheme.colorScheme.onSurfaceVariant, style = style, textAlign = align)
}

private val TvFace.Playing.teller: TvTeller
    get() = when (from) {
        TvFrom.PHONE -> TvTeller.THE_TV
        TvFrom.HOME -> TvTeller.THE_TV_ABOUT_HOME
        TvFrom.ANOTHER_APP -> TvTeller.THE_TV_ABOUT_ANOTHER_APP
    }

private fun String.asASentence() = replaceFirstChar(Char::uppercase)

@Composable
private fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}

private fun clock(ms: Long): String = DateUtils.formatElapsedTime(ms.coerceAtLeast(0) / MS_PER_S)

private const val MS_PER_S = 1_000L
private const val BEHIND_WORDS = 0.85f
