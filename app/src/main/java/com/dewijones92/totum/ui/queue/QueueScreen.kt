package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.ui.common.scrollsAway

@Composable
fun QueueScreen(container: AppContainer, modifier: Modifier = Modifier) {
    val targets = container.targets
    val selected by targets.selected.collectAsStateWithLifecycle()
    Column(modifier = modifier.fillMaxSize()) {
        TargetChips(targets, Modifier.scrollsAway())
        val remote = selected
        if (remote == null) {
            QueuePage(container, rememberPhoneSurface(container), Modifier.weight(1f))
        } else {
            RemoteQueue(targets, remote, Modifier.weight(1f))
        }
    }
}
