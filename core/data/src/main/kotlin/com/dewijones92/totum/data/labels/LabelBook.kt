package com.dewijones92.totum.data.labels

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.KnownLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.Voices
import com.dewijones92.totum.domain.canHaveLabels
import com.dewijones92.totum.domain.longOnesSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** The one place that learns labels and gives them out (ADR 343). It asks nobody: it reads what was fetched anyway. */
public class LabelBook(
    private val store: ItemLabelStore,
    private val scope: CoroutineScope,
    private val cpu: CoroutineContext = Dispatchers.Default,
) {
    public val known: StateFlow<KnownLabels> = store.observe().stateIn(scope, SharingStarted.Eagerly, KnownLabels())

    private val oneAtATime = Mutex()

    /** What was read since the start, so that a feed with a thousand episodes costs only its new one. */
    private val alreadyRead = HashMap<MediaItemId, Int>()

    /** The words of [item], if somebody asked for all of them and it is a kind that has labels. */
    public suspend fun read(item: MediaItem, via: String) {
        if (item.description == null || !item.canHaveLabels) return
        read(listOf(MakersWords(item.id, item.title, item.description, item.author)), via)
    }

    /** [via] names the answer the words came in, for the log. Neither the words nor a title is in it. */
    public suspend fun read(words: List<MakersWords>, via: String): Unit = withContext(cpu) {
        oneAtATime.withLock {
            val fresh = words.filter { alreadyRead[it.id] != it.hashCode() }
            if (fresh.isEmpty()) return@withLock
            judge(fresh, via)
            fresh.forEach { alreadyRead[it.id] = it.hashCode() }
        }
    }

    private suspend fun judge(words: List<MakersWords>, via: String) {
        val had = known.value.ofItems
        val judged = words.associate { it.id to LabelJudge.judge(it) }
        LabelSource.entries.filter { it != LabelSource.YOU }.forEach { by ->
            val said = judged.mapValues { it.value[by] ?: Said() }.filter { (id, says) -> !says.isEmpty || id in had }
            if (said.isNotEmpty()) store.say(by, said)
        }
        val all = judged.values.flatMap { it.values }
        val clips = all.mapNotNull { it.clip as? Clip.Of }
        if (all.any { !it.isEmpty }) {
            Diag.log(
                TAG,
                "dewidebug labels: read the words of ${words.size} item(s) from $via: " +
                    "${judged.values.count { of -> of.values.any { it.voices == Voices.SEVERAL } }} conversation(s), " +
                    "${clips.size} clip(s), ${clips.count { it.fullId != null }} of them with the whole one",
            )
        }
    }

    /** What a person says of [item]. Empty lets Totum decide again. */
    public fun setByHand(item: MediaItem, said: Said) {
        Diag.log(TAG, "dewidebug labels: ${item.id.value} set by hand to $said; it was ${known.value.of(item)}")
        scope.launch { store.say(LabelSource.YOU, mapOf(item.id to said)) }
    }

    /** The same for all from the channel or show of [item], also what comes later. */
    public fun setForItsSource(item: MediaItem, said: Said) {
        Diag.log(TAG, "dewidebug labels: ${item.longOnesSource()} set by hand to $said, all of it")
        scope.launch { store.sayOfSource(LabelSource.YOU, item.longOnesSource(), said) }
    }

    /** Numbers only, for a report. */
    public fun summaryOf(items: List<MediaItem>): String {
        val now = known.value
        val judged = items.filter { it.canHaveLabels }
        val labels = judged.map(now::of)
        fun by(source: LabelSource) = labels.count { it.voices?.by == source || it.clip?.by == source }
        return "${judged.size} to judge: ${labels.count { it.voices != null }} know who talks, " +
            "${labels.count { it.clip?.answer is Clip.Of }} clips; " +
            LabelSource.entries.joinToString { "${by(it)} by ${it.name.lowercase()}" } +
            "; ${now.ofSources.size} channel(s) by hand"
    }

    private companion object {
        const val TAG = "labels"
    }
}
