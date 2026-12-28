package com.dewijones92.totum.di

import android.content.Context
import com.dewijones92.totum.playback.AppPreferencesCaptionStore
import com.dewijones92.totum.playback.Media3PlaybackController
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackSpeedStore
import com.dewijones92.totum.playback.VolumeBoostStore
import com.dewijones92.totum.settings.setting
import com.dewijones92.totum.targets.castTo
import com.dewijones92.totum.targets.queuePlayedOn
import kotlinx.coroutines.launch

internal fun playbackControllerOf(
    c: AppContainer,
    context: Context,
    speedStore: PlaybackSpeedStore,
    boostStore: VolumeBoostStore,
): PlaybackController = Media3PlaybackController(
    context,
    c.applicationScope,
    c.randomStarts,
    speedStore,
    boostStore,
    onPlay = { item, kind ->
        c.applicationScope.launch {
            val on = c.targets.queuePlayedOn(c.playbackController.castTo())
            recordPlay(c.playHistoryStore, c.downloadManager, item, kind, on)
        }
    },
    silenceMode = c.appPreferences.setting(c.applicationScope) { it.silenceMode },
    speechGates = c.appPreferences.setting(c.applicationScope) { it.speechGate },
    rewindOnResume = c.appPreferences.setting(c.applicationScope) { it.rewindOnResume },
    sourceSkips = c.appPreferences.setting(c.applicationScope) { it.sourceSkips },
    silentTailEnds = c.appPreferences.setting(c.applicationScope) { it.silentTailEnds },
    captionStore = AppPreferencesCaptionStore(c.appPreferences),
    shield = c.aiFeatures.spoilerShield,
)
