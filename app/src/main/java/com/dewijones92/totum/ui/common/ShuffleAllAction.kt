package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.queue.PlacementChooser
import com.dewijones92.totum.shuffle.ShuffleAll
import com.dewijones92.totum.shuffle.ShuffleTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

const val SHUFFLE_ALL_TAG = "shuffle-all"

@Composable
fun ShuffleAllAction(
    shuffleAll: ShuffleAll,
    scope: CoroutineScope,
    chooser: PlacementChooser,
    target: ShuffleTarget,
    wide: Boolean = false,
    tag: String = SHUFFLE_ALL_TAG,
) {
    val running by shuffleAll.operations.running.collectAsStateWithLifecycle()
    val loaded = running.firstOrNull { it.key == target.key }?.found
    val begin = rememberShuffleStarter(shuffleAll, scope, chooser)
    val onTap = { begin(target) }
    val label = loaded?.let { pluralStringResource(R.plurals.shuffle_all_loading, it, it) }
        ?: stringResource(R.string.shuffle_all)
    if (wide) {
        OutlinedButton(
            onClick = onTap,
            enabled = loaded == null,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag(tag),
        ) {
            Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(label)
        }
    } else if (loaded != null) {
        Text(label, modifier = Modifier.padding(horizontal = 8.dp).testTag(tag))
    } else {
        IconButton(onClick = onTap, modifier = Modifier.testTag(tag)) {
            Icon(Icons.Filled.Shuffle, contentDescription = stringResource(R.string.shuffle_all_of, target.title))
        }
    }
}

@Composable
fun rememberShuffleStarter(
    shuffleAll: ShuffleAll,
    scope: CoroutineScope,
    chooser: PlacementChooser,
): (ShuffleTarget) -> Unit {
    return { target ->
        val hasShorts = target.sources.any { it is MediaSource.VideoChannel }
        val begin = { placement: PlayPlacement, startAtRandom: Boolean, includeShorts: Boolean ->
            scope.launch { shuffleAll.shuffle(target, includeShorts, startAtRandom, placement = placement) }
            Unit
        }
        if (hasShorts) {
            chooser.askToShuffleWithShorts("shuffle all", target.title, go = begin)
        } else {
            chooser.askToShuffle("shuffle all", target.title) { placement, startAtRandom ->
                begin(placement, startAtRandom, false)
            }
        }
    }
}
