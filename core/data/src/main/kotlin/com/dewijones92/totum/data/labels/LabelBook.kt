package com.dewijones92.totum.data.labels

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.KnownLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.Voices
import com.dewijones92.totum.domain.canHaveLabels
import com.dewijones92.totum.domain.longOnesSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** The one place that learns labels and gives them out (ADR 343). It asks nobody: it reads what was fetched anyway. */
public class LabelBook(
    private val store: ItemLabelStore,
    scope: CoroutineScope,
    private val cpu: CoroutineContext = Dispatchers.Default,
) {
    public val known: StateFlow<KnownLabels> = store.observe().stateIn(scope, SharingStarted.Eagerly, KnownLabels())

    /** [via] names the answer the words came in, for the log. Neither the words nor a title is in it. */
    public suspend fun read(words: List<MakersWords>, via: String): Unit = withContext(cpu) {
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
    public suspend fun setByHand(item: MediaItem, said: Said) {
        Diag.log(TAG, "dewidebug labels: ${item.id.value} set by hand to $said; it was ${known.value.of(item)}")
        store.say(LabelSource.YOU, mapOf(item.id to said))
    }

    /** The same for all from the channel or show of [item], also what comes later. */
    public suspend fun setForItsSource(item: MediaItem, said: Said) {
        Diag.log(TAG, "dewidebug labels: ${item.longOnesSource()} set by hand to $said, all of it")
        store.sayOfSource(LabelSource.YOU, item.longOnesSource(), said)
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
