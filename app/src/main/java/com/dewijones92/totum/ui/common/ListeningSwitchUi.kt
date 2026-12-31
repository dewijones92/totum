package com.dewijones92.totum.ui.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.Listening
import com.dewijones92.totum.playback.R as PlaybackR

class ListeningSwitchUi(val target: Listening?, val onTap: (String) -> Unit)

val LocalListeningSwitch = compositionLocalOf<ListeningSwitchUi?> { null }

@Composable
fun SwitchListeningButton(from: String, modifier: Modifier = Modifier) {
    switchListeningItem(from)?.let { MoreItemIcon(it, modifier) }
}

@Composable
internal fun switchListeningItem(from: String): MoreItem? {
    val ui = LocalListeningSwitch.current ?: return null
    val toMusic = (ui.target ?: return null) == Listening.MUSIC
    return MoreItem(
        label = stringResource(if (toMusic) R.string.switch_to_music else R.string.switch_to_talk),
        icon = if (toMusic) Icons.Filled.MusicNote else Icons.Filled.Mic,
        tag = switchListeningTag(from),
        description = stringResource(
            if (toMusic) PlaybackR.string.playback_switch_to_music else PlaybackR.string.playback_switch_to_talk,
        ),
    ) { ui.onTap(from) }
}

@Composable
fun listeningSwitchUi(container: AppContainer): ListeningSwitchUi {
    val target by container.listeningSwitcher.target.collectAsStateWithLifecycle()
    val switcher = container.listeningSwitcher
    return remember(target, switcher) { ListeningSwitchUi(target, switcher::tap) }
}

fun switchListeningTag(from: String): String = "switch-listening-$from"
