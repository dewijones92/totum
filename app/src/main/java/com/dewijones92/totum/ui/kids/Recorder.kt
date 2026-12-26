package com.dewijones92.totum.ui.kids

import android.Manifest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Driver
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.ownvoice.OwnVoice
import com.dewijones92.totum.ownvoice.OwnVoiceStep
import com.dewijones92.totum.ui.common.rememberAskOrOpenSettings

internal class Recorder(
    val corner: KidsCorner,
    val voice: OwnVoice,
    val step: OwnVoiceStep,
    val kept: Set<Clip>,
    val earlier: Map<Clip, String>,
    val record: (Clip) -> Unit,
) {
    val busy: Boolean get() = step is OwnVoiceStep.Recording

    fun forgetHello() {
        val about = when (step) {
            is OwnVoiceStep.Recording -> step.clip
            is OwnVoiceStep.Waiting -> step.clip
            else -> null
        }
        if (about == Driver.HELLO) voice.drop()
        voice.delete(Driver.HELLO)
    }
}

@Composable
internal fun rememberRecorder(corner: KidsCorner, voice: OwnVoice): Recorder {
    val step by voice.step.collectAsStateWithLifecycle()
    val kept by voice.kept.collectAsStateWithLifecycle()
    val earlier by voice.earlier.collectAsStateWithLifecycle()
    var wanted by remember { mutableStateOf<Clip?>(null) }
    val ask = rememberAskOrOpenSettings(Manifest.permission.RECORD_AUDIO) { wanted?.let(voice::record) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { voice.outOfSight() }
    DisposableEffect(Unit) {
        voice.leave()
        onDispose {
            voice.leave()
            corner.voice.stop()
        }
    }
    return Recorder(corner, voice, step, kept, earlier) { clip ->
        wanted = clip
        if (voice.mayListen) voice.record(clip) else ask()
    }
}
