package com.dewijones92.totum.kids

import android.media.MediaMetadataRetriever
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

internal class TimedKidsVoice(
    private val noted: SilentKidsVoice,
    private val recordedMs: Map<String, Long> = emptyMap(),
) : KidsVoice {
    private class Turn(val soundMs: Long?, val clips: List<Clip>, val squeaks: Boolean = false) {
        var begun = false
        val left = ArrayDeque(listOfNotNull(soundMs?.let { "a sound of $it ms" }) + clips.map(Clip::key))
    }

    private val turns = MutableStateFlow<Turn?>(null)
    private val lengths = mutableMapOf<Clip, Long>()
    override val saying = noted.saying
    override val sounding = noted.sounding
    val cut = mutableListOf<String>()
    val heard = mutableListOf<Clip>()

    override fun say(clips: List<Clip>, after: ShortArray?) {
        if (clips.isEmpty() && after == null) return
        noted.say(clips, after)
        val by = clips.joinToString { it.key }.ifEmpty { "a sound" }
        begins(Turn(after?.let(::msOf), clips), by)
    }

    override fun squeak(sound: ShortArray) {
        noted.squeak(sound)
        if (!sounding.value) begins(Turn(msOf(sound), emptyList(), squeaks = true), by = "a squeak")
    }

    override fun stop() {
        noted.stop()
        begins(next = null, by = "silence")
    }

    suspend fun speaks() {
        turns.collectLatest { turn ->
            if (turn == null) return@collectLatest
            turn.soundMs?.let {
                delay(1)
                turn.begun = true
                delay(it - 1)
                turn.left.removeFirst()
            }
            turn.clips.forEach { clip ->
                if (turns.value === turn) saying.value = clip
                delay(recordedMs[clip.word.value] ?: lengths.getOrPut(clip) { lengthOf(clip) })
                turn.left.removeFirst()
                heard += clip
            }
            if (turns.value === turn) rests()
        }
    }

    private fun begins(next: Turn?, by: String) {
        val before = turns.value
        if (before != null && before.left.isNotEmpty() && !before.isOneOfAStrum()) cut += "${before.left} by $by"
        saying.value = null
        turns.value = next
        sounding.value = next != null
    }

    private fun Turn.isOneOfAStrum() = clips.isEmpty() && (squeaks || !begun)

    private fun rests() {
        saying.value = null
        sounding.value = false
    }

    private fun msOf(sound: ShortArray): Long = sound.size * 1_000L / OwnTake.RATE
}

internal fun lengthOf(clip: Clip): Long {
    if (clip !in Clips.all) return 0
    val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
    return MediaMetadataRetriever().use { reader ->
        assets.openFd(clip.asset).use { reader.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        checkNotNull(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
    }
}
