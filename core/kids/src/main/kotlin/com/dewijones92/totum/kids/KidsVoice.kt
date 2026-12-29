package com.dewijones92.totum.kids

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

interface KidsVoice {
    val saying: StateFlow<Clip?>
    val sounding: StateFlow<Boolean>
    fun say(clips: List<Clip>, after: ShortArray? = null)
    fun squeak(sound: ShortArray)
    fun stop()
}

suspend fun KidsVoice.settles(atLeastMs: Long = 0) {
    delay(atLeastMs)
    if (!sounding.value) return
    withTimeoutOrNull(LONGEST_WAIT_MS) { comesToRest() }
        ?: Diag.log(KIDS_LOG, "the voice is still not done after $LONGEST_WAIT_MS ms; the game goes on")
}

private suspend fun KidsVoice.comesToRest() {
    do {
        sounding.first { !it }
        delay(A_BREATH_MS)
    } while (sounding.value)
}

suspend fun KidsVoice.isQuiet(forMs: Long) {
    do {
        withTimeoutOrNull(LONGEST_WAIT_MS) { sounding.first { !it } }
            ?: return Diag.log(KIDS_LOG, "a sound lasts over $LONGEST_WAIT_MS ms; nobody waits for it")
    } while (withTimeoutOrNull(forMs) { sounding.first { it } } != null)
}

internal const val LONGEST_WAIT_MS = 10_000L
internal const val A_BREATH_MS = 300L

class SilentKidsVoice : KidsVoice {
    val said = mutableListOf<List<Clip>>()
    val before = mutableListOf<ShortArray>()
    var squeaks = 0
        private set
    var stops = 0
        private set
    override val saying = MutableStateFlow<Clip?>(null)
    override val sounding = MutableStateFlow(false)

    override fun say(clips: List<Clip>, after: ShortArray?) {
        said += clips
        if (after != null) before += after
    }

    override fun squeak(sound: ShortArray) {
        squeaks++
    }

    override fun stop() {
        stops++
    }
}
