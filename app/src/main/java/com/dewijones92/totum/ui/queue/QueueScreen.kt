package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.ui.common.scrollsAway

@Composable
fun QueueScreen(container: AppContainer, modifier: Modifier = Modifier) {
    val selected by container.targets.selected.collectAsStateWithLifecycle()
    Column(modifier = modifier.fillMaxSize()) {
        TargetChips(container.targets, Modifier.scrollsAway())
        val device = selected
        key(device) {
            if (device == null) {
                QueuePage(container, rememberPhoneSurface(container), Modifier.weight(1f))
            } else {
                DeviceQueuePage(container, device, Modifier.weight(1f))
            }
        }
    }
}
