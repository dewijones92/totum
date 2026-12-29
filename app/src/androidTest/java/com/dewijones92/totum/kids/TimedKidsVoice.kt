package com.dewijones92.totum.kids

import android.media.MediaMetadataRetriever
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class TimedKidsVoice(
    private val noted: SilentKidsVoice,
    private val recordedMs: Map<String, Long> = emptyMap(),
) : KidsVoice {
    private class Playing(val ms: Long, val clip: Clip?, val alone: Boolean = false, val squeaks: Boolean = false) {
        var begun = false
        var over = false
        var gone = false
        val name = clip?.key ?: "a sound of $ms ms"
    }

    private val started = Channel<Playing>(Channel.UNLIMITED)
    private val lengths = mutableMapOf<Clip, Long>()
    private val turns = SoundsInTurn(::spoken, ::noise, ::ended, noted.saying, noted.sounding)
    private var by = ""
    private var alone = false
    private var squeaks = false
    override val saying = noted.saying
    override val sounding = noted.sounding
    val cut = mutableListOf<String>()
    val heard = mutableListOf<Clip>()

    override fun say(clips: List<Clip>, after: ShortArray?) {
        if (clips.isEmpty() && after == null) return
        noted.say(clips, after)
        by = clips.joinToString { it.key }.ifEmpty { "a sound" }
        alone = clips.isEmpty()
        squeaks = false
        turns.say(clips, after)
    }

    override fun squeak(sound: ShortArray) {
        noted.squeak(sound)
        by = "a squeak"
        alone = true
        squeaks = true
        turns.squeak(sound)
    }

    override fun stop() {
        noted.stop()
        by = "silence"
        turns.stop()
    }

    suspend fun speaks() = coroutineScope {
        for (one in started) launch { lasts(one) }
    }

    private suspend fun lasts(one: Playing) {
        delay(1)
        one.begun = true
        delay(one.ms - 1)
        if (one.gone) return
        one.over = true
        one.clip?.let(heard::add)
        turns.over(one)
    }

    private fun spoken(clip: Clip) = starts(
        Playing(recordedMs[clip.word.value] ?: lengths.getOrPut(clip) { lengthOf(clip) }, clip),
    )

    private fun noise(sound: ShortArray) = starts(Playing(msOf(sound), clip = null, alone, squeaks))

    private fun starts(one: Playing): Playing = one.also { started.trySend(it) }

    private fun ended(one: Playing) {
        one.gone = true
        if (!one.over && !one.isOneOfAStrum()) cut += "${one.name} by $by"
    }

    private fun Playing.isOneOfAStrum() = alone && (squeaks || !begun)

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
