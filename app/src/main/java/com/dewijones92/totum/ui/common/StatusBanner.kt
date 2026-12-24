package com.dewijones92.totum.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@Composable
fun StatusBanner(
    content: BannerContent?,
    tag: String,
    padStatusBar: Boolean,
    modifier: Modifier = Modifier,
    banners: BannerVisibility = rememberBannerVisibility(),
) {
    val cover = rememberBannerCover()
    LaunchedEffect(banners, tag, content?.identity, content?.broken, banners.ends[tag]) {
        banners.watch(tag, content, cover)
    }
    LaunchedEffect(banners, tag, content) { content?.let { banners.reworded(tag, it) } }
    if (content == null) return
    val unseen = LocalAnimationsHidden.current
    val up = banners.isUp(tag, content)
    val shown = remember { MutableTransitionState(up) }
    shown.targetState = up
    LaunchedEffect(banners, tag, shown) {
        snapshotFlow { shown.isIdle && !shown.currentState }.collect { gone -> if (gone) banners.exitFinished(tag) }
    }
    AnimatedVisibility(
        visibleState = shown,
        enter = if (unseen) EnterTransition.None else expandVertically() + fadeIn(),
        exit = if (unseen) ExitTransition.None else shrinkVertically() + fadeOut(),
    ) {
        val broken = content.broken
        Surface(
            color = if (broken) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.tertiaryContainer
            },
            contentColor = if (broken) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onTertiaryContainer
            },
            modifier = modifier.fillMaxWidth().testTag(tag),
        ) {
            Column(
                Modifier
                    .then(
                        if (padStatusBar) {
                            Modifier.windowInsetsPadding(WindowInsets.statusBars).testTag(padsStatusBarTag(tag))
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(content.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                content.lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun rememberBannerCover(): StateFlow<BannerCover> {
    val shellCovered = LocalAnimationsHidden.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val shell by rememberUpdatedState(shellCovered)
    val cover = remember { MutableStateFlow(bannerCoverOf(shellCovered, lifecycle.currentState)) }
    SideEffect { cover.value = bannerCoverOf(shellCovered, lifecycle.currentState) }
    DisposableEffect(lifecycle, cover) {
        val stop = cover.followLifecycle(lifecycle) { shell }
        onDispose { stop() }
    }
    return cover
}
